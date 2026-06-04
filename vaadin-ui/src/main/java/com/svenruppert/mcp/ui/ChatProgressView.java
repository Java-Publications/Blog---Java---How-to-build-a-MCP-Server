package com.svenruppert.mcp.ui;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Pre;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Vertical timeline of {@link ChatProgress} events.
 */
public final class ChatProgressView extends Div {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public ChatProgressView() {
        addClassName("recipe-progress");
    }

    public void clear() {
        removeAll();
    }

    public void append(ChatProgress event) {
        Div row = new Div();
        row.addClassName("recipe-progress__row");
        row.addClassName("recipe-progress__row--" + event.kind().name().toLowerCase());

        Icon icon = new Icon(iconFor(event.kind()));
        icon.addClassName("recipe-progress__icon");

        Span time = new Span(TIME_FMT.format(
                LocalTime.ofInstant(event.at(), ZoneId.systemDefault())));
        time.addClassName("recipe-progress__time");

        Span label = new Span(event.label());
        label.addClassName("recipe-progress__label");

        Div head = new Div(icon, time, label);
        head.addClassName("recipe-progress__head");
        row.add(head);

        if (event.detail() != null && !event.detail().isBlank()) {
            Pre detail = new Pre(event.detail());
            detail.addClassName("recipe-progress__detail");
            row.add(detail);
        }

        add(row);
        getElement().executeJs("this.scrollTop = this.scrollHeight");
    }

    private static VaadinIcon iconFor(ChatProgress.Kind k) {
        return switch (k) {
            case INFO        -> VaadinIcon.INFO_CIRCLE_O;
            case STREAM      -> VaadinIcon.PAPERPLANE;
            case TOOL_CALL   -> VaadinIcon.COG;
            case TOOL_RESULT -> VaadinIcon.CHECK_CIRCLE_O;
            case SUCCESS     -> VaadinIcon.CHECK_CIRCLE;
            case ERROR       -> VaadinIcon.WARNING;
        };
    }
}
