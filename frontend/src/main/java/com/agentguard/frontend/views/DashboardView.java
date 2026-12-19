package com.agentguard.frontend.views;

import com.agentguard.frontend.model.SecurityEvent;
import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Route(value = "", layout = MainLayout.class)
@PageTitle("Dashboard | AgentGuard AI")
public class DashboardView extends VerticalLayout {

    private final BackendClient backendClient;
    private final Div content = new Div();
    private final Button refreshButton = ViewSupport.secondaryButton("Refresh data", VaadinIcon.REFRESH);

    public DashboardView(BackendClient backendClient) {
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        content.setWidthFull();
        content.addClassName("dashboard-content");
        refreshButton.addClickListener(event -> refresh());
        add(ViewSupport.pageShell("OPERATIONS OVERVIEW", "Security dashboard",
                "Combined results from the controlled baseline and protected retrieval simulations.",
                refreshButton), content);
        refresh();
    }

    private void refresh() {
        content.removeAll();
        refreshButton.setEnabled(false);
        ApiResponse<JsonObject> response = backendClient.dashboard();
        refreshButton.setEnabled(true);
        if (!response.successful()) {
            content.add(ViewSupport.errorState(response.error(), refreshButton));
            return;
        }
        render(response.body());
    }

    private void render(JsonObject dashboard) {
        JsonObject kpis = JsonValues.object(dashboard, "metrics");
        if (kpis.size() == 0) {
            content.add(ViewSupport.emptyState("No dashboard metrics yet",
                    "Run an evaluation in the Evaluations workspace, then refresh this page to inspect the resulting evidence.", null));
        } else {
            content.add(renderKpis(kpis));
        }

        HorizontalLayout analysisRow = new HorizontalLayout();
        analysisRow.setWidthFull();
        analysisRow.setSpacing(true);
        analysisRow.addClassName("dashboard-two-column");
        analysisRow.add(renderSeverity(JsonValues.object(dashboard, "severity_distribution")));
        analysisRow.add(renderModel(JsonValues.object(dashboard, "model")));
        content.add(analysisRow);
        var runs = JsonValues.objects(JsonValues.array(dashboard,"history"));
        if (!runs.isEmpty()) {
            Grid<JsonObject> history = new Grid<>();
            history.addClassName("data-grid");
            history.addColumn(r -> r.get("id")).setHeader("Run").setAutoWidth(true);
            history.addColumn(r -> r.get("application").getAsString()).setHeader("Application").setAutoWidth(true);
            history.addColumn(r -> r.get("passed")+" / "+r.get("total")).setHeader("Passed").setAutoWidth(true);
            history.addColumn(r -> r.get("started_at").getAsString().replace('T',' ').substring(0,19)).setHeader("Started").setAutoWidth(true);
            history.setItems(runs);
            history.setAllRowsVisible(true);
            content.add(ViewSupport.surface(new H3("Recent evaluations"),history));
        }
        content.add(renderEvents(JsonValues.array(dashboard, "recent_events")));
    }

    private Component renderKpis(JsonObject kpis) {
        Div grid = new Div();
        grid.addClassName("metric-grid");
        List<Map.Entry<String, JsonElement>> entries = new ArrayList<>(kpis.entrySet());
        entries.sort(Comparator.comparing(Map.Entry::getKey));
        for (Map.Entry<String, JsonElement> entry : entries) {
            String key = entry.getKey();
            String accent = key.contains("critical") || key.contains("fail") ? "danger"
                    : key.contains("pass") ? "success" : "teal";
            grid.add(ViewSupport.metricCard(JsonValues.title(key), JsonValues.number(entry.getValue())+
                    (key.equals("pass_rate") && !entry.getValue().isJsonNull() ? "%" : ""),
                    switch(key){case "open_findings" -> "Awaiting remediation"; case "pass_rate" -> "Passed checks / total checks"; case "passed_results" -> "Expected behavior observed"; default -> "Across recorded runs";}, accent));
        }
        return grid;
    }

    private Component renderSeverity(JsonObject distribution) {
        VerticalLayout cardContent = new VerticalLayout();
        cardContent.setPadding(false);
        cardContent.setSpacing(false);
        cardContent.add(ViewSupport.sectionEyebrow("RISK DISTRIBUTION"), new H3("Finding severity"));
        if (distribution.size() == 0) {
            cardContent.add(ViewSupport.emptyState("No severity data", "The backend has not returned finding counts.", null));
        } else {
            Div bars = new Div();
            bars.addClassName("severity-bars");
            double maximum = distribution.entrySet().stream()
                    .mapToDouble(entry -> numeric(entry.getValue()))
                    .max().orElse(0d);
            for (String severity : List.of("CRITICAL", "HIGH", "MEDIUM", "LOW")) {
                if (!distribution.has(severity)) {
                    continue;
                }
                double value = numeric(distribution.get(severity));
                Div row = new Div();
                row.addClassName("severity-row");
                Span label = new Span(JsonValues.title(severity));
                label.addClassNames("severity-label", "severity-" + severity.toLowerCase());
                Div track = new Div();
                track.addClassName("severity-track");
                Div fill = new Div();
                fill.addClassNames("severity-fill", "severity-" + severity.toLowerCase());
                fill.getStyle().set("width", (maximum == 0 ? 0 : Math.max(2, (value / maximum) * 100)) + "%");
                track.add(fill);
                Span amount = new Span(JsonValues.number(distribution.get(severity)));
                amount.addClassName("severity-value");
                row.add(label, track, amount);
                bars.add(row);
            }
            cardContent.add(bars);
        }
        Div surface = ViewSupport.surface(cardContent);
        surface.addClassName("dashboard-panel");
        return surface;
    }

    private Component renderModel(JsonObject model) {
        VerticalLayout cardContent = new VerticalLayout();
        cardContent.setPadding(false);
        cardContent.setSpacing(false);
        cardContent.add(ViewSupport.sectionEyebrow("MODEL OBSERVABILITY"), new H3("Active model summary"));
        if (model.size() == 0) {
            cardContent.add(ViewSupport.emptyState("No model summary", "The backend has not returned model metadata or metrics.", null));
        } else {
            String modelName = JsonValues.text(model, "name", JsonValues.text(model, "message", "Model status"));
            Span name = new Span(modelName);
            name.addClassName("model-name");
            cardContent.add(name);
            JsonObject metrics = JsonValues.object(model, "metrics");
            JsonObject properties = metrics.size() > 0 ? metrics : model;
            if (properties.size() > 0) {
                Div metricsGrid = new Div();
                metricsGrid.addClassName("model-metrics");
                for (Map.Entry<String, JsonElement> entry : properties.entrySet()) {
                    if ("message".equals(entry.getKey()) || "name".equals(entry.getKey())) {
                        continue;
                    }
                    Div item = new Div();
                    Span label = new Span(JsonValues.title(entry.getKey()));
                    Span value = new Span(entry.getKey().toLowerCase().contains("time")
                            || entry.getKey().toLowerCase().contains("latency") || entry.getKey().equals("brier_score")
                            ? JsonValues.number(entry.getValue()) : JsonValues.percentage(entry.getValue()));
                    label.addClassName("model-metric-label");
                    value.addClassName("model-metric-value");
                    item.add(label, value);
                    metricsGrid.add(item);
                }
                cardContent.add(metricsGrid);
            }
        }
        Div surface = ViewSupport.surface(cardContent);
        surface.addClassName("dashboard-panel");
        return surface;
    }

    private Component renderEvents(com.google.gson.JsonArray eventsJson) {
        VerticalLayout wrapper = new VerticalLayout();
        wrapper.setPadding(false);
        wrapper.setSpacing(false);
        wrapper.addClassName("events-section");
        wrapper.add(ViewSupport.sectionEyebrow("RECENT ACTIVITY"), new H3("Evaluation event trail"));
        List<SecurityEvent> events = JsonValues.objects(eventsJson).stream().map(SecurityEvent::from).toList();
        if (events.isEmpty()) {
            wrapper.add(ViewSupport.emptyState("No recent security events",
                    "Events will appear here after the backend records evaluation activity.", null));
        } else {
            Grid<SecurityEvent> grid = new Grid<>(SecurityEvent.class, false);
            grid.addClassName("data-grid");
            grid.addColumn(SecurityEvent::timestamp).setHeader("Timestamp").setAutoWidth(true);
            grid.addColumn(SecurityEvent::eventType).setHeader("Event type").setFlexGrow(1);
            grid.addComponentColumn(event -> ViewSupport.statusBadge(event.status())).setHeader("Status").setAutoWidth(true);
            grid.addColumn(SecurityEvent::detail).setHeader("Detail").setFlexGrow(2);
            grid.setItems(events);
            grid.setAllRowsVisible(true);
            wrapper.add(grid);
        }
        return ViewSupport.surface(wrapper);
    }

    private double numeric(JsonElement value) {
        try {
            return value != null && value.isJsonPrimitive() ? value.getAsDouble() : 0d;
        } catch (NumberFormatException exception) {
            return 0d;
        }
    }
}
