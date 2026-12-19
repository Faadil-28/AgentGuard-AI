package com.agentguard.frontend.views;

import com.agentguard.frontend.config.BackendProperties;
import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

@Route(value = "settings", layout = MainLayout.class)
@PageTitle("Settings | AgentGuard AI")
public class SettingsView extends VerticalLayout {
    private final BackendClient backendClient;
    private final BackendProperties properties;
    private final Button check = ViewSupport.secondaryButton("Check local API", VaadinIcon.REFRESH);
    private final Div result = new Div();

    public SettingsView(BackendClient backendClient, BackendProperties properties, com.agentguard.frontend.security.AuthSession session) {
        this.backendClient = backendClient;
        this.properties = properties;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        result.addClassName("health-container");
        check.addClickListener(event -> checkHealth());
        add(ViewSupport.pageShell("LOCAL CONFIGURATION", "Connection and service visibility",
                "The server-side backend URL is configurable through environment variables; credentials are never shown in this interface.", check),
                connection(), result);
        if ("ADMIN".equals(session.role())) add(provider());
        checkHealth();
    }

    private Component provider() {
        var cfg = backendClient.groqStatus();
        if (!cfg.successful()) return new Paragraph(cfg.error());
        var model = new com.vaadin.flow.component.combobox.ComboBox<String>("Groq model for this check");
        var choices = new java.util.ArrayList<String>();
        cfg.body().getAsJsonArray("models").forEach(m -> choices.add(m.getAsString()));
        model.setItems(choices);
        model.setWidth("290px");
        model.setValue(JsonValues.text(cfg.body(),"model",choices.getFirst()));
        boolean live = cfg.body().get("enabled").getAsBoolean();
        Paragraph message = new Paragraph(live ? "Sends only the fictional Cedar due-date question to Groq." :
            "Local fixture only. External requests require a server key and confirmed free plan.");
        Button probe = ViewSupport.secondaryButton(live ? "Check Groq" : "Run local fixture",VaadinIcon.PLAY);
        model.addValueChangeListener(e -> probe.setEnabled(e.getValue()!=null));
        probe.addClickListener(e -> {
            var response = backendClient.probe(model.getValue());
            if (!response.successful()) { message.setText(response.error()); return; }
            var data = response.body();
            String summary = JsonValues.text(data,"mode","") + " · " + model.getValue();
            if (data.has("matched")) summary += " · " + (data.get("matched").getAsBoolean() ? "Matched" : "Mismatch")
                + " · " + data.get("latency_ms") + " ms · Tokens " + JsonValues.text(data.getAsJsonObject("usage"),"total_tokens","unreported");
            else summary += " · " + JsonValues.text(data,"status","") + " · Due 12 June";
            if (data.has("retry_seconds")) summary += " · Retry in " + data.get("retry_seconds") + " seconds";
            message.setText(summary);
        });
        return ViewSupport.surface(new VerticalLayout(new H3("Synthetic provider check"),model,probe,message));
    }

    private Component connection() {
        VerticalLayout block = new VerticalLayout();
        block.setPadding(false);
        block.setSpacing(false);
        block.add(ViewSupport.sectionEyebrow("CONFIGURED BACKEND"), new H3("Local service connection"));
        block.add(row("FastAPI base URL", properties.getBaseUrl()));
        block.add(row("Connect timeout", properties.getConnectTimeoutSeconds() + " seconds"));
        block.add(row("Request timeout", properties.getRequestTimeoutSeconds() + " seconds"));
        Paragraph note = new Paragraph("Set AGENTGUARD_BACKEND_BASE_URL before starting the dashboard to change the service endpoint.");
        note.addClassName("muted-copy");
        block.add(note);
        return ViewSupport.surface(block);
    }

    private void checkHealth() {
        result.removeAll();
        ApiResponse<JsonObject> response = backendClient.health();
        if (!response.successful()) {
            result.add(ViewSupport.errorState(response.error(), check));
            return;
        }
        JsonObject health = response.body();
        JsonObject model = JsonValues.object(health, "model");
        Div cards = new Div();
        cards.addClassNames("metric-grid", "health-metric-grid");
        cards.add(ViewSupport.metricCard("Service status", JsonValues.text(health, "status", "-"), "Value returned by /health", "teal"));
        cards.add(ViewSupport.metricCard("Model available", JsonValues.display(model.get("available"), "-"), "Value returned by /health", "teal"));
        cards.add(ViewSupport.metricCard("Service time", JsonValues.text(health, "time", "-"), "Value returned by /health", "teal"));
        result.add(cards);
    }

    private Div row(String label, String value) {
        Div row = new Div();
        row.addClassName("setting-row");
        Span key = new Span(label);
        key.addClassName("setting-label");
        Span current = new Span(value);
        current.addClassName("setting-value");
        row.add(key, current);
        return row;
    }
}
