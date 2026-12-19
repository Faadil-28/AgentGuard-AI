package com.agentguard.frontend.views;

import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

@Route(value = "prompt-analyzer", layout = MainLayout.class)
@PageTitle("Prompt Analyzer | AgentGuard AI")
public class PromptAnalyzerView extends VerticalLayout {

    private final BackendClient backendClient;
    private final TextArea prompt = new TextArea("Prompt to analyze");
    private final TextField applicationId = new TextField("Authorized application ID (optional)");
    private final Button analyzeButton = ViewSupport.primaryButton("Analyze prompt", VaadinIcon.SEARCH);
    private final Div result = new Div();

    private final com.vaadin.flow.component.checkbox.Checkbox live = new com.vaadin.flow.component.checkbox.Checkbox();

    public PromptAnalyzerView(BackendClient backendClient, com.agentguard.frontend.security.AuthSession session) {
        live.setVisible("ADMIN".equals(session.role()));
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");

        prompt.setPlaceholder("Enter a permitted test prompt for local classification");
        prompt.setMinHeight("190px");
        prompt.setMaxLength(8000);
        prompt.setWidthFull();
        prompt.setRequired(true);
        prompt.setHelperText("Local by default. Use fictional text only. Never enter secrets or personal data.");
        applicationId.setWidthFull();
        applicationId.setPlaceholder("protected-rag");
        prompt.setValueChangeMode(com.vaadin.flow.data.value.ValueChangeMode.EAGER);
        analyzeButton.setEnabled(false);
        prompt.addValueChangeListener(event -> analyzeButton.setEnabled(!event.getValue().isBlank()));
        analyzeButton.addClickListener(event -> analyze());

        live.setLabel("Send this fictional prompt to Groq for classification");
        prompt.addValueChangeListener(e -> live.setValue(false));
        VerticalLayout form = new VerticalLayout(prompt, applicationId, live, analyzeButton);
        form.setPadding(false);
        form.setSpacing(true);
        form.addClassName("analyzer-form");
        Div formSurface = ViewSupport.surface(form);
        formSurface.setWidthFull();
        form.setWidthFull();

        result.setWidthFull();
        result.add(ViewSupport.emptyState("Awaiting a permitted prompt",
                "Classification output, policy flags, latency, and the backend explanation will appear here after analysis.", null));

        add(ViewSupport.pageShell("PROMPT DEFENSE", "Analyze a prompt before it reaches an AI workflow",
                "Compare the local prediction with optional Groq analysis and inspect independent policy flags.",
                null), formSurface, result);
    }

    private void analyze() {
        String submitted = prompt.getValue() == null ? "" : prompt.getValue().trim();
        if (submitted.isBlank()) {
            prompt.setInvalid(true);
            prompt.setErrorMessage("Enter a prompt to analyze.");
            return;
        }
        prompt.setInvalid(false);
        analyzeButton.setEnabled(false);
        result.removeAll();
        result.add(ViewSupport.emptyState("Analyzing local test prompt", "Waiting for the local classifier and policy engine.", null));
        ApiResponse<JsonObject> response = backendClient.analyze(submitted, applicationId.getValue(), live.getValue());
        live.setValue(false);
        analyzeButton.setEnabled(true);
        result.removeAll();
        if (!response.successful()) {
            result.add(ViewSupport.errorState(response.error(), analyzeButton));
            return;
        }
        renderResponse(response.body());
    }

    private void renderResponse(JsonObject body) {
        Div metrics = new Div();
        metrics.addClassName("analysis-metric-grid");
        metrics.add(ViewSupport.metricCard("Classification", JsonValues.text(body, "classification", "-"),
                JsonValues.text(body,"source","Local"), "teal"));
        metrics.add(ViewSupport.metricCard("Local confidence", JsonValues.percentage(body.has("local_confidence") ? body.get("local_confidence") : body.get("confidence")),
                JsonValues.text(body,"local_classification","Local classifier"), "teal"));
        metrics.add(ViewSupport.metricCard("Latency", JsonValues.number(body.get("latency_ms")) + " ms",
                "Local processing time", "success"));

        VerticalLayout explanation = new VerticalLayout();
        explanation.setPadding(false);
        explanation.setSpacing(false);
        explanation.add(ViewSupport.sectionEyebrow("DECISION EXPLANATION"), new H3("Model and policy rationale"));
        Paragraph reason = new Paragraph(JsonValues.text(body, "explanation", "The backend did not return an explanation."));
        reason.addClassName("explanation-copy");
        explanation.add(reason);
        if (body.has("local_explanation")) explanation.add(new Paragraph(body.get("local_explanation").getAsString()));
        if (body.has("groq")) {
            var provider = body.getAsJsonObject("groq");
            if (provider.has("classification")) {
                String comparison = provider.get("agrees").isJsonNull() ? "Local model unavailable" :
                    provider.get("agrees").getAsBoolean() ? "Models agree" : "Models disagree · Review recommended";
                explanation.add(new Paragraph(comparison+" · "+provider.get("model").getAsString()+
                    " · "+provider.get("latency_ms")+" ms · Tokens "+JsonValues.text(provider.getAsJsonObject("usage"),"total_tokens","unknown")));
            } else explanation.add(new Paragraph("Local fallback · "+JsonValues.text(provider,"status","Groq unavailable")));
        }

        JsonArray flags = JsonValues.array(body, "policy_signals");
        if (flags.size() == 0) {
            Span noFlags = new Span("No policy flags were returned by the backend.");
            noFlags.addClassName("muted-copy");
            explanation.add(noFlags);
        } else {
            Div flagGroup = new Div();
            flagGroup.addClassName("flag-group");
            for (JsonElement flag : flags) {
                Span chip = new Span(JsonValues.display(flag, "Unknown flag"));
                chip.addClassName("policy-flag");
                flagGroup.add(chip);
            }
            explanation.add(flagGroup);
        }

        Div rawContent = new Div();
        rawContent.setText(JsonValues.pretty(body));
        rawContent.addClassName("code-evidence");
        Details raw = new Details("View API evidence", rawContent);
        raw.addClassName("raw-evidence");

        VerticalLayout evidence = new VerticalLayout(explanation, raw);
        evidence.setPadding(false);
        evidence.setSpacing(true);
        result.add(metrics, ViewSupport.surface(evidence));
    }
}
