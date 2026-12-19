package com.agentguard.frontend.views;

import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.util.Map;

@Route(value = "model-lab", layout = MainLayout.class)
@PageTitle("Model Lab | AgentGuard AI")
public class ModelLabView extends VerticalLayout {

    private final BackendClient backendClient;
    private final Button refreshButton = ViewSupport.secondaryButton("Refresh model data", VaadinIcon.REFRESH);
    private final Div content = new Div();

    public ModelLabView(BackendClient backendClient) {
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        content.setWidthFull();
        refreshButton.addClickListener(event -> refresh());
        add(ViewSupport.pageShell("MODEL LAB", "Prompt classifier performance",
                "This workspace presents only metadata and metrics currently published through the dashboard API.", refreshButton), content);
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
        JsonObject model = JsonValues.object(response.body(), "model");
        if (model.size() == 0) {
            content.add(ViewSupport.emptyState("Model metrics are not available", "Train and evaluate the local model, then expose the resulting metadata through the dashboard API.", null));
            return;
        }
        render(model);
    }

    private void render(JsonObject model) {
        String name = JsonValues.text(model, "name", JsonValues.text(model, "message", "Model status"));
        VerticalLayout summary = new VerticalLayout();
        summary.setPadding(false);
        summary.setSpacing(false);
        summary.add(ViewSupport.sectionEyebrow("ACTIVE CLASSIFIER"), new H3(name));
        Paragraph note = new Paragraph("Metrics below are reported by the backend; they are not synthesized by the dashboard.");
        note.addClassName("muted-copy");
        if (model.has("dataset")) {
            var sizes = model.getAsJsonObject("dataset");
            note.setText(sizes.get("train_rows")+" training prompts · "+sizes.get("test_rows")+
                " held-out prompts. Selection uses the highest mean injection F1 across five training folds.");
        }
        summary.add(note);
        if (model.has("version")) {
            summary.add(new Span("Version "+model.get("version").getAsString()+" · Fit and save "+model.get("training_seconds")+
                " s · Batch prediction "+model.get("prediction_ms")+" ms per prompt"));
        }
        content.add(ViewSupport.surface(summary));

        JsonObject metrics = JsonValues.object(model, "metrics");
        JsonObject displayData = metrics.size() > 0 ? metrics : model;
        if (displayData.size() > 0) {
            Div metricGrid = new Div();
        metricGrid.addClassNames("metric-grid", "model-lab-grid");
            for (Map.Entry<String, JsonElement> entry : displayData.entrySet()) {
                String key = entry.getKey().toLowerCase();
                String display = key.contains("rate") || key.contains("accuracy") || key.contains("precision") || key.contains("recall") || key.contains("f1")
                        ? JsonValues.percentage(entry.getValue()) : JsonValues.display(entry.getValue(), "-");
                metricGrid.add(ViewSupport.metricCard(JsonValues.title(entry.getKey()), display,
                        "Held-out test split", "teal"));
            }
            content.add(metricGrid);
        } else {
            content.add(ViewSupport.emptyState("No model details were returned", "The dashboard API did not return model metadata or metrics.", null));
        }

        if(model.has("validation")) {
            VerticalLayout scores = new VerticalLayout(new H3("Training validation · mean injection F1"));
            JsonValues.object(model,"validation").entrySet().forEach(e -> {
                var bar = new com.vaadin.flow.component.progressbar.ProgressBar(0,1,e.getValue().getAsDouble());
                bar.setWidthFull();
                scores.add(new Span(JsonValues.title(e.getKey())+" · "+JsonValues.percentage(e.getValue())),bar);
            });
            var m = model.getAsJsonArray("matrix");
            scores.add(new H3("Held-out confusion matrix"),new Paragraph("Columns show predicted normal and injection counts."));
            for(int i=0;i<2;i++) {
                var row=m.get(i).getAsJsonArray();
                scores.add(new Span((i==0?"Normal":"Injection")+"  ·  "+row.get(0)+"  /  "+row.get(1)));
            }
            var curves = backendClient.curves();
            if (curves.successful()) {
                var plot = new com.vaadin.flow.component.html.Image("data:image/png;base64,"+
                    curves.body().get("image").getAsString(),"Held-out ROC and precision-recall curves");
                plot.setWidthFull();
                scores.add(new Details("ROC and precision-recall curves",plot));
            }
            content.add(ViewSupport.surface(scores));
        }
        Div rawContent = new Div();
        rawContent.setText(JsonValues.pretty(model));
        rawContent.addClassName("code-evidence");
        Details evidence = new Details("View model metadata returned by API", rawContent);
        evidence.addClassName("raw-evidence");
        content.add(ViewSupport.surface(evidence));
    }
}
