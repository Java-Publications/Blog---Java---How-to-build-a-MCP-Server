package com.svenruppert.mcp.ui;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.applayout.DrawerToggle;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.sidenav.SideNav;
import com.vaadin.flow.component.sidenav.SideNavItem;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared application frame. Hosts the navigation drawer, the global branding
 * header, the model picker and the MCP status badge; both the Comparison view
 * and the MCP Walkthrough view render inside the layout's content area.
 */
public final class MainLayout extends AppLayout implements HasLogger {

    private final SessionServices services = SessionServices.get();
    private final Span statusBadge = new Span();
    private final ComboBox<String> modelSelect = new ComboBox<>();

    private volatile boolean pollingStopped;
    private volatile Boolean lastMcpAlive;

    public MainLayout() {
        addClassName("recipe-shell-layout");
        setPrimarySection(Section.DRAWER);
        addToNavbar(buildNavbar());
        addToDrawer(buildDrawer());

        addAttachListener(ev -> {
            UI ui = ev.getUI();
            pollingStopped = false;
            lastMcpAlive = null;
            Thread.startVirtualThread(() -> loadModels(ui));
            Thread.startVirtualThread(() -> pollMcp(ui));
        });
        addDetachListener(ev -> pollingStopped = true);
    }

    // ---------------------------------------------------------------- chrome

    private Div buildNavbar() {
        Div navbar = new Div();
        navbar.addClassName("recipe-header");

        DrawerToggle toggle = new DrawerToggle();
        toggle.addClassName("recipe-header__drawer-toggle");

        Div logo = new Div(new Icon(VaadinIcon.CUTLERY));
        logo.addClassName("recipe-header__logo");

        Div titleBox = new Div();
        titleBox.addClassName("recipe-header__title");
        H1 title = new H1("Recipe Assistant");
        Span tag = new Span("AI cooking companion - powered by MCP");
        titleBox.add(title, tag);

        modelSelect.setPlaceholder("Loading models...");
        modelSelect.setAllowCustomValue(false);
        modelSelect.setClearButtonVisible(false);
        modelSelect.setEnabled(false);
        modelSelect.setWidth("260px");
        modelSelect.setItems(services.ollama().model());
        modelSelect.setValue(services.ollama().model());
        modelSelect.getElement().setProperty("title",
                "LLM model used by both the comparison and the walkthrough");
        modelSelect.addValueChangeListener(ev -> {
            String picked = ev.getValue();
            if (picked != null && !picked.isBlank()) {
                services.ollama().setModel(picked);
            }
        });

        Div modelBox = new Div(new Icon(VaadinIcon.CONNECT_O), modelSelect);
        modelBox.addClassName("recipe-header__model");

        statusBadge.setText("Checking MCP server...");
        statusBadge.getClassNames().clear();
        statusBadge.addClassNames("recipe-header__status", "recipe-header__status--unknown");

        navbar.add(toggle, logo, titleBox, modelBox, statusBadge);
        return navbar;
    }

    private SideNav buildDrawer() {
        SideNav nav = new SideNav();
        nav.addClassName("recipe-nav");

        SideNavItem comparison = new SideNavItem("Comparison",
                MainView.class, VaadinIcon.SPLIT_H.create());
        SideNavItem walkthrough = new SideNavItem("MCP Server — Step by Step",
                WalkthroughView.class, VaadinIcon.STEP_FORWARD.create());
        nav.addItem(comparison, walkthrough);

        return nav;
    }

    // -------------------------------------------------------- model polling

    private void loadModels(UI ui) {
        List<String> models = services.ollama().listModels();
        try {
            ui.access(() -> {
                String current = services.ollama().model();
                List<String> items = new ArrayList<>(models);
                if (current != null && !current.isBlank() && !items.contains(current)) {
                    items.addFirst(current);
                }
                modelSelect.setItems(items);
                if (current != null && !current.isBlank()) {
                    modelSelect.setValue(current);
                } else if (!items.isEmpty()) {
                    modelSelect.setValue(items.getFirst());
                }
                modelSelect.setEnabled(!items.isEmpty());
            });
        } catch (UIDetachedException ignored) {
            // The user navigated away before models loaded; nothing to update.
        }
    }

    private void pollMcp(UI ui) {
        while (!pollingStopped) {
            boolean alive;
            try {
                alive = services.mcp().ping();
            } catch (Throwable t) {
                alive = false;
            }
            if (lastMcpAlive == null || lastMcpAlive != alive) {
                lastMcpAlive = alive;
                boolean isAlive = alive;
                try {
                    ui.access(() -> applyMcpStatus(isAlive));
                } catch (UIDetachedException uiGone) {
                    return;
                }
            }
            try {
                Thread.sleep(Duration.ofSeconds(3));
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void applyMcpStatus(boolean alive) {
        List.of(
                "recipe-header__status--ok",
                "recipe-header__status--down",
                "recipe-header__status--unknown").forEach(statusBadge.getClassNames()::remove);
        if (alive) {
            statusBadge.addClassName("recipe-header__status--ok");
            statusBadge.setText("MCP server connected");
        } else {
            statusBadge.addClassName("recipe-header__status--down");
            statusBadge.setText("MCP server offline");
        }
    }
}