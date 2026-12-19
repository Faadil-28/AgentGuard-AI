package com.agentguard.frontend.views;

import com.agentguard.frontend.util.JsonValues;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;

import java.util.Locale;

final class ViewSupport {

    private ViewSupport() {
    }

    static VerticalLayout pageShell(String eyebrow, String title, String description, Component action) {
        VerticalLayout shell = new VerticalLayout();
        shell.setPadding(false);
        shell.setSpacing(true);
        shell.setWidthFull();
        shell.addClassName("page-shell");

        VerticalLayout copy = new VerticalLayout();
        copy.setPadding(false);
        copy.setSpacing(false);
        Span eyebrowLabel = new Span(eyebrow);
        eyebrowLabel.addClassName("eyebrow");
        H2 heading = new H2(title);
        heading.addClassName("page-title");
        Paragraph supporting = new Paragraph(description);
        supporting.addClassName("page-description");
        copy.add(eyebrowLabel, heading, supporting);

        HorizontalLayout header = new HorizontalLayout(copy, action == null ? new Div() : action);
        header.setAlignItems(HorizontalLayout.Alignment.CENTER);
        header.setJustifyContentMode(HorizontalLayout.JustifyContentMode.BETWEEN);
        header.setWidthFull();
        header.addClassName("page-header");
        shell.add(header);
        return shell;
    }

    static Div surface(Component... children) {
        Div surface = new Div(children);
        surface.addClassName("surface");
        return surface;
    }

    static Div emptyState(String title, String description, Component action) {
        VerticalLayout content = new VerticalLayout();
        content.setPadding(false);
        content.setSpacing(false);
        content.setAlignItems(VerticalLayout.Alignment.CENTER);
        content.addClassName("empty-state-inner");
        Icon icon = VaadinIcon.INBOX.create();
        icon.addClassName("empty-state-icon");
        H3 heading = new H3(title);
        Paragraph body = new Paragraph(description);
        body.addClassName("muted-copy");
        content.add(icon, heading, body);
        if (action != null) {
            content.add(action);
        }
        Div wrapper = new Div(content);
        wrapper.addClassName("empty-state");
        return wrapper;
    }

    static Div errorState(String message, Button retry) {
        VerticalLayout content = new VerticalLayout();
        content.setPadding(false);
        content.setSpacing(false);
        content.setAlignItems(VerticalLayout.Alignment.CENTER);
        Icon icon = VaadinIcon.WARNING.create();
        icon.addClassName("error-state-icon");
        H3 title = new H3("Backend data is unavailable");
        Paragraph copy = new Paragraph(message);
        copy.addClassName("muted-copy");
        content.add(icon, title, copy, retry);
        Div wrapper = new Div(content);
        wrapper.addClassName("error-state");
        return wrapper;
    }

    static Span statusBadge(String value) {
        String safe = value == null || value.isBlank() ? "UNVERIFIED" : value;
        Span badge = new Span(JsonValues.title(safe));
        badge.addClassNames("status-badge", "status-" + safe.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-"));
        return badge;
    }

    static Div metricCard(String label, String value, String description, String accent) {
        Span labelElement = new Span(label);
        labelElement.addClassName("metric-label");
        Span valueElement = new Span(value);
        valueElement.addClassName("metric-value");
        Span descriptionElement = new Span(description);
        descriptionElement.addClassName("metric-description");
        Div card = new Div(labelElement, valueElement, descriptionElement);
        card.addClassNames("metric-card", accent == null ? "" : "accent-" + accent);
        return card;
    }

    static Button secondaryButton(String text, VaadinIcon icon) {
        Button button = new Button(text, icon.create());
        button.addClassName("secondary-action");
        return button;
    }

    static Button primaryButton(String text, VaadinIcon icon) {
        Button button = new Button(text, icon.create());
        button.addClassName("primary-action");
        return button;
    }

    static Span sectionEyebrow(String text) {
        Span label = new Span(text);
        label.addClassName("section-eyebrow");
        return label;
    }
}
