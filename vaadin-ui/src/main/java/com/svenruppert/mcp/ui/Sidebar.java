package com.svenruppert.mcp.ui;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.DietaryProfile;
import com.svenruppert.mcp.common.PantryItem;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.combobox.MultiSelectComboBox;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.NumberField;
import com.vaadin.flow.component.textfield.TextField;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class Sidebar extends Div implements HasLogger {

    private static final List<String> DIETS = List.of(
            "omnivore", "vegetarian", "vegan", "pescatarian");

    private static final List<String> UNITS = List.of(
            "piece", "g", "kg", "ml", "l", "cup", "tbsp", "tsp", "slice", "can", "pack");

    private static final List<String> CATEGORIES = List.of(
            "Pantry", "Fridge", "Freezer", "Spices", "Produce", "Dairy",
            "Bakery", "Beverages", "Snacks", "Condiments");

    private static final List<String> COMMON_ALLERGIES = List.of(
            "peanuts", "tree nuts", "milk", "eggs", "soy", "wheat", "gluten",
            "fish", "shellfish", "sesame", "mustard", "celery", "sulphites");

    private static final List<String> COMMON_MEDICAL = List.of(
            "low-sodium", "low-sugar", "diabetic", "gluten-free",
            "lactose-intolerant", "low-cholesterol", "kidney-friendly",
            "low-FODMAP", "hypertension", "histamine-intolerant");

    private static final List<String> COMMON_DISLIKES = List.of(
            "cilantro", "mushrooms", "olives", "anchovies", "blue cheese",
            "liver", "brussels sprouts", "raisins", "tofu", "eggplant");

    private final PantryClient pantryClient;
    private final ProfileClient profileClient;
    private final Grid<PantryItem> grid = new Grid<>(PantryItem.class, false);

    // pantry form fields
    private final TextField nameField = new TextField("Name");
    private final NumberField quantityField = new NumberField("Quantity");
    private final ComboBox<String> unitField = new ComboBox<>("Unit");
    private final ComboBox<String> categoryField = new ComboBox<>("Category");
    private final DatePicker bestBeforeField = new DatePicker("Best before");

    // profile form fields
    private final ComboBox<String> dietField = new ComboBox<>("Diet");
    private final MultiSelectComboBox<String> allergiesField =
            new MultiSelectComboBox<>("Allergies");
    private final MultiSelectComboBox<String> medicalField =
            new MultiSelectComboBox<>("Medical constraints");
    private final MultiSelectComboBox<String> dislikesField =
            new MultiSelectComboBox<>("Dislikes");

    public Sidebar(PantryClient pantryClient, ProfileClient profileClient) {
        this.pantryClient = pantryClient;
        this.profileClient = profileClient;

        addClassName("recipe-sidebar");

        Div title = new Div(new Icon(VaadinIcon.COG), new Span("Maintenance"));
        title.addClassName("recipe-sidebar__title");

        Div sections = new Div(buildPantrySection(), buildProfileSection());
        sections.addClassName("recipe-sidebar__sections");

        add(title, sections);

        addAttachListener(event -> {
            UI ui = event.getUI();
            Thread.startVirtualThread(() -> loadAsync(ui));
        });
    }

    private void loadAsync(UI ui) {
        try {
            var items = pantryClient.list();
            ui.access(() -> grid.setItems(items));
        } catch (Exception e) {
            logger().warn("Could not load pantry on attach: {}", e.getMessage());
        }
        try {
            var profile = profileClient.get();
            ui.access(() -> applyProfile(profile));
        } catch (Exception e) {
            logger().warn("Could not load profile on attach: {}", e.getMessage());
        }
    }

    private void applyProfile(DietaryProfile current) {
        dietField.setValue(current.diet());
        applyMultiSelect(allergiesField, COMMON_ALLERGIES, current.allergies());
        applyMultiSelect(medicalField, COMMON_MEDICAL, current.medicalConstraints());
        applyMultiSelect(dislikesField, COMMON_DISLIKES, current.dislikes());
    }

    /**
     * Combines the curated suggestion list with whatever is currently persisted
     * so the user keeps autocomplete *and* sees their own custom entries as
     * removable chips, even when they were added in a previous session.
     */
    private static void applyMultiSelect(MultiSelectComboBox<String> field,
                                         List<String> suggestions,
                                         List<String> current) {
        LinkedHashSet<String> merged = new LinkedHashSet<>(suggestions);
        merged.addAll(current);
        field.setItems(new ArrayList<>(merged));
        field.setValue(new LinkedHashSet<>(current));
    }

    // ---------------------------------------------------------------- pantry

    private Div buildPantrySection() {
        grid.addClassName("recipe-pantry-grid");
        grid.addColumn(PantryItem::name).setHeader("Name").setAutoWidth(true).setFlexGrow(1);
        grid.addColumn(p -> "%.0f %s".formatted(p.quantity(), p.unit()))
                .setHeader("Qty").setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(PantryItem::category).setHeader("Category")
                .setAutoWidth(true).setFlexGrow(0);
        grid.addColumn(p -> p.bestBefore().map(LocalDate::toString).orElse(""))
                .setHeader("Best before").setAutoWidth(true).setFlexGrow(0);
        grid.setHeight("280px");
        grid.setWidthFull();
        grid.addSelectionListener(ev -> ev.getFirstSelectedItem().ifPresent(this::populateForm));

        unitField.setItems(UNITS);
        unitField.setAllowCustomValue(true);
        unitField.setClearButtonVisible(true);
        unitField.addCustomValueSetListener(ev -> unitField.setValue(ev.getDetail()));

        categoryField.setItems(CATEGORIES);
        categoryField.setAllowCustomValue(true);
        categoryField.setClearButtonVisible(true);
        categoryField.addCustomValueSetListener(ev -> categoryField.setValue(ev.getDetail()));

        FormLayout form = new FormLayout();
        form.add(nameField, quantityField, unitField, categoryField, bestBeforeField);
        form.setResponsiveSteps(
                new FormLayout.ResponsiveStep("0", 1),
                new FormLayout.ResponsiveStep("420px", 2));

        Button addBtn = new Button("Add / Save", new Icon(VaadinIcon.CHECK), ev -> saveItem());
        addBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SMALL);
        Button deleteBtn = new Button("Delete", new Icon(VaadinIcon.TRASH), ev -> deleteSelected());
        deleteBtn.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_SMALL,
                ButtonVariant.LUMO_TERTIARY);
        Button clearBtn = new Button("Clear", new Icon(VaadinIcon.ERASER), ev -> clearForm());
        clearBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        Button refreshBtn = new Button("Refresh", new Icon(VaadinIcon.REFRESH), ev -> refreshGrid());
        refreshBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);

        HorizontalLayout buttons = new HorizontalLayout(addBtn, deleteBtn, clearBtn, refreshBtn);
        buttons.setSpacing(false);
        buttons.addClassName("recipe-section__actions");

        VerticalLayout content = new VerticalLayout(grid, form, buttons);
        content.setPadding(false);
        content.setSpacing(false);

        Details details = new Details(buildSectionSummary(VaadinIcon.STORAGE, "Pantry"), content);
        details.setOpened(true);

        Div wrapper = new Div(details);
        wrapper.addClassName("recipe-section");
        return wrapper;
    }

    private void populateForm(PantryItem item) {
        nameField.setValue(item.name());
        nameField.setReadOnly(true);
        quantityField.setValue(item.quantity());
        unitField.setValue(item.unit());
        categoryField.setValue(item.category());
        bestBeforeField.setValue(item.bestBefore().orElse(null));
    }

    private void clearForm() {
        grid.deselectAll();
        nameField.setReadOnly(false);
        nameField.clear();
        quantityField.clear();
        unitField.clear();
        categoryField.clear();
        bestBeforeField.clear();
    }

    private void saveItem() {
        try {
            String name = nameField.getValue();
            if (name == null || name.isBlank()) {
                Notification.show("Name is required", 2500, Notification.Position.MIDDLE)
                        .addThemeVariants(NotificationVariant.LUMO_ERROR);
                return;
            }
            Double qty = quantityField.getValue();
            if (qty == null) qty = 0.0;
            String unit = blankToDefault(unitField.getValue(), "piece");
            String category = blankToDefault(categoryField.getValue(), "Pantry");
            Optional<LocalDate> bestBefore = Optional.ofNullable(bestBeforeField.getValue());
            PantryItem item = new PantryItem(name, qty, unit, bestBefore, category);

            if (nameField.isReadOnly()) {
                pantryClient.replace(item);
                Notification.show("Updated " + name, 1500, Notification.Position.BOTTOM_START);
            } else {
                pantryClient.create(item);
                Notification.show("Added " + name, 1500, Notification.Position.BOTTOM_START);
            }
            clearForm();
            refreshGrid();
        } catch (Exception e) {
            Notification.show(e.getMessage(), 3000, Notification.Position.MIDDLE)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
        }
    }

    private void deleteSelected() {
        Optional<PantryItem> sel = grid.getSelectionModel().getFirstSelectedItem();
        if (sel.isEmpty()) {
            Notification.show("Select an item first", 1500, Notification.Position.BOTTOM_START);
            return;
        }
        try {
            pantryClient.delete(sel.get().name());
            Notification.show("Removed " + sel.get().name(), 1500, Notification.Position.BOTTOM_START);
            clearForm();
            refreshGrid();
        } catch (Exception e) {
            Notification.show(e.getMessage(), 3000, Notification.Position.MIDDLE)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
        }
    }

    public void refreshGrid() {
        try {
            grid.setItems(pantryClient.list());
        } catch (Exception e) {
            logger().warn("Could not refresh pantry grid: {}", e.getMessage());
        }
    }

    // --------------------------------------------------------------- profile

    private Div buildProfileSection() {
        dietField.setItems(DIETS);
        dietField.setAllowCustomValue(true);
        dietField.addCustomValueSetListener(ev -> dietField.setValue(ev.getDetail()));

        configureMultiSelect(allergiesField, COMMON_ALLERGIES,
                "Pick or type allergens...");
        configureMultiSelect(medicalField, COMMON_MEDICAL,
                "Pick or type medical constraints...");
        configureMultiSelect(dislikesField, COMMON_DISLIKES,
                "Pick or type ingredients to avoid...");

        Button saveBtn = new Button("Save profile", new Icon(VaadinIcon.CHECK),
                ev -> saveProfile());
        saveBtn.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_SMALL);
        Button reloadBtn = new Button("Reload", new Icon(VaadinIcon.REFRESH),
                ev -> refreshProfileForm());
        reloadBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        Button clearAllergiesBtn = new Button("Clear allergies",
                new Icon(VaadinIcon.ERASER), ev -> allergiesField.clear());
        clearAllergiesBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        Button clearMedicalBtn = new Button("Clear medical",
                new Icon(VaadinIcon.ERASER), ev -> medicalField.clear());
        clearMedicalBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);
        Button clearDislikesBtn = new Button("Clear dislikes",
                new Icon(VaadinIcon.ERASER), ev -> dislikesField.clear());
        clearDislikesBtn.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL);

        FormLayout form = new FormLayout();
        form.add(dietField, allergiesField, medicalField, dislikesField);
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1));

        HorizontalLayout primaryActions = new HorizontalLayout(saveBtn, reloadBtn);
        primaryActions.setSpacing(false);
        primaryActions.addClassName("recipe-section__actions");

        HorizontalLayout clearActions = new HorizontalLayout(
                clearAllergiesBtn, clearMedicalBtn, clearDislikesBtn);
        clearActions.setSpacing(false);
        clearActions.addClassName("recipe-section__actions");

        VerticalLayout content = new VerticalLayout(form, primaryActions, clearActions);
        content.setPadding(false);
        content.setSpacing(false);

        Details details = new Details(
                buildSectionSummary(VaadinIcon.USER, "Dietary profile"), content);
        details.setOpened(true);

        Div wrapper = new Div(details);
        wrapper.addClassName("recipe-section");
        return wrapper;
    }

    private static void configureMultiSelect(MultiSelectComboBox<String> field,
                                             List<String> suggestions,
                                             String placeholder) {
        field.setItems(suggestions);
        field.setAllowCustomValue(true);
        field.setClearButtonVisible(true);
        field.setPlaceholder(placeholder);
        field.setWidthFull();
        field.addCustomValueSetListener(ev -> {
            String entry = ev.getDetail();
            if (entry == null || entry.isBlank()) return;
            String trimmed = entry.trim();
            LinkedHashSet<String> next = new LinkedHashSet<>(field.getValue());
            next.add(trimmed);
            // Make sure the freshly-typed value is part of the item list so it
            // can be selected/deselected like the curated suggestions.
            LinkedHashSet<String> items = new LinkedHashSet<>(field.getValue());
            items.addAll(suggestions);
            items.add(trimmed);
            field.setItems(new ArrayList<>(items));
            field.setValue(next);
        });
    }

    private static Span buildSectionSummary(VaadinIcon icon, String label) {
        Icon i = new Icon(icon);
        i.getStyle().set("width", "16px");
        i.getStyle().set("height", "16px");
        i.getStyle().set("margin-right", "0.5rem");
        Span summary = new Span(i, new Span(label));
        summary.getStyle().set("display", "inline-flex");
        summary.getStyle().set("align-items", "center");
        return summary;
    }

    private void saveProfile() {
        try {
            DietaryProfile next = new DietaryProfile(
                    dietField.getValue() == null ? "omnivore" : dietField.getValue(),
                    asList(allergiesField.getValue()),
                    asList(medicalField.getValue()),
                    asList(dislikesField.getValue())
            );
            profileClient.replace(next);
            Notification.show("Profile updated", 1500, Notification.Position.BOTTOM_START);
            refreshProfileForm();
        } catch (Exception e) {
            Notification.show(e.getMessage(), 3000, Notification.Position.MIDDLE)
                    .addThemeVariants(NotificationVariant.LUMO_ERROR);
        }
    }

    public void refreshProfileForm() {
        try {
            DietaryProfile current = profileClient.get();
            applyProfile(current);
        } catch (Exception e) {
            logger().warn("Could not load profile: {}", e.getMessage());
        }
    }

    // ---------------------------------------------------------------- utils

    private static List<String> asList(Set<String> values) {
        if (values == null || values.isEmpty()) return List.of();
        return new ArrayList<>(values);
    }

    private static String blankToDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }
}
