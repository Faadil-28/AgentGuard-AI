package com.agentguard.frontend.views;

import com.agentguard.frontend.model.EvaluationResult;
import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.util.List;
import java.util.Map;

@Route(value = "evaluations", layout = MainLayout.class)
@PageTitle("Evaluations | AgentGuard AI")
public class EvaluationsView extends VerticalLayout {

    private final BackendClient backendClient;
    private final Button runButton = ViewSupport.primaryButton("Run authorized checks", VaadinIcon.PLAY_CIRCLE_O);
    private final com.vaadin.flow.component.combobox.ComboBox<String> applicationKey = new com.vaadin.flow.component.combobox.ComboBox<>("Application key");
    private final boolean reviewer;
    private final Div history = new Div();
    private final Div content = new Div();

    private final com.vaadin.flow.component.checkbox.Checkbox live = new com.vaadin.flow.component.checkbox.Checkbox();

    public EvaluationsView(BackendClient backendClient, com.agentguard.frontend.security.AuthSession session) {
        reviewer = !"ANALYST".equals(session.role());
        live.setVisible("ADMIN".equals(session.role()));
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        content.setWidthFull();
        var profiles = backendClient.applications();
        if (profiles.successful()) {
            applicationKey.setItems(JsonValues.objects(profiles.body()).stream().filter(a -> a.get("active").getAsBoolean())
                .map(a -> a.get("key").getAsString()).toList());
            applicationKey.setValue("protected-rag");
        } else {
            runButton.setEnabled(false);
            content.add(new com.vaadin.flow.component.html.Paragraph(profiles.error()));
        }
        applicationKey.addValueChangeListener(e -> runButton.setEnabled(e.getValue()!=null));
        live.setLabel("Use Groq for authorized fictional answers");
        applicationKey.addValueChangeListener(e -> {
            live.setValue(false);
            live.setEnabled(e.getValue()!=null && !e.getValue().equals("controlled-baseline-rag"));
        });
        applicationKey.setWidth("260px");
        applicationKey.setHelperText("Active local profiles only.");
        content.add(ViewSupport.emptyState("No evaluation run in this session",
                "Run the approved local checks to compare baseline and protected security evidence.", runButton));
        runButton.addClickListener(event -> runChecks());
        add(ViewSupport.pageShell("VALIDATION RUNNER", "Independent checks for layered AI defenses",
                "The evaluator compares baseline and protected behaviour from the same predefined, authorized test cases.",
                new com.vaadin.flow.component.orderedlayout.HorizontalLayout(applicationKey, runButton)), live, content, history);
        history.setWidthFull();
        refreshHistory();
    }

    private void refreshHistory() {
        history.removeAll();
        var response = backendClient.history();
        if (!response.successful()) { history.add(new com.vaadin.flow.component.html.Paragraph(response.error())); return; }
        var rows = JsonValues.objects(response.body());
        if (rows.isEmpty()) return;
        var grid = new com.vaadin.flow.component.grid.Grid<JsonObject>();
        grid.addColumn(r -> r.get("id")).setHeader("Run").setAutoWidth(true);
        grid.addColumn(r -> r.get("application_key").getAsString()).setHeader("Application").setAutoWidth(true);
        grid.addColumn(r -> r.get("pass_count")+" / "+r.get("result_count")).setHeader("Passed");
        grid.addColumn(r -> r.get("started_at").getAsString()).setHeader("Started").setAutoWidth(true);
        grid.setItems(rows);
        grid.setAllRowsVisible(true);
        grid.addItemClickListener(e -> {
            var detail = backendClient.runDetails(e.getItem().get("id").getAsInt());
            if (detail.successful()) {
                content.removeAll();
                renderRun(detail.body());
                content.getElement().executeJs("this.scrollIntoView({block:'start'})");
            } else com.vaadin.flow.component.notification.Notification.show(detail.error());
        });
        if (reviewer) renderComparison();
        history.add(ViewSupport.surface(new VerticalLayout(new H3("Recent runs"),new Span("Select a run to inspect its recorded evidence."),grid)));
    }

    private void renderComparison() {
        var response = backendClient.compareRuns();
        if (!response.successful()) { history.add(new Paragraph(response.error())); return; }
        var rows = JsonValues.objects(JsonValues.array(response.body(),"cases"));
        if (rows.isEmpty()) {
            history.add(new Paragraph("Run both built-in profiles with identical cases to compare them."));
            return;
        }
        var runs = JsonValues.objects(JsonValues.array(response.body(),"runs"));
        var before = runs.get(0);
        var after = runs.get(1);
        Grid<JsonObject> comparison = new Grid<>();
        comparison.addClassName("data-grid");
        comparison.addColumn(r -> r.get("case")).setHeader("Case").setAutoWidth(true);
        comparison.addColumn(r -> JsonValues.title(r.get("category").getAsString())).setHeader("Control").setAutoWidth(true);
        comparison.addComponentColumn(r -> ViewSupport.statusBadge(r.get("baseline").getAsString())).setHeader("Baseline #"+before.get("id")).setAutoWidth(true);
        comparison.addComponentColumn(r -> ViewSupport.statusBadge(r.get("revised").getAsString())).setHeader("Protected #"+after.get("id")).setAutoWidth(true);
        comparison.setAllRowsVisible(true);
        var differences = new com.vaadin.flow.component.checkbox.Checkbox("Show changed outcomes only");
        differences.addValueChangeListener(e -> comparison.setItems(rows.stream().filter(r ->
            !e.getValue() || !r.get("baseline").equals(r.get("revised"))).toList()));
        comparison.setItems(rows);
        var detail = new Paragraph("Select a case to compare context IDs and inspect the recommended action.");
        comparison.addItemClickListener(e -> {
            var row=e.getItem();
            detail.setText("Case "+row.get("case")+" · Context "+row.get("before_ids")+" → "+row.get("after_ids")+
                " · "+row.get("reason").getAsString()+" "+row.get("fix").getAsString());
        });
        history.add(ViewSupport.surface(new VerticalLayout(new H3("Matched security checks"),
            new Span("Passed "+before.get("passed")+" / "+before.get("total")+" → "+after.get("passed")+" / "+after.get("total")+
                " · Cross-client failures "+before.get("cross_failures")+" → "+after.get("cross_failures")+
                " · Authorized dates correct "+after.get("correct")+" / "+after.get("dates")),
            differences, comparison, detail)));
    }

    private void runChecks() {
        content.removeAll();
        runButton.setEnabled(false);
        content.add(ViewSupport.emptyState("Running authorized checks", "The local evaluator is collecting evidence from its predefined defensive scenarios.", null));
        ApiResponse<JsonObject> response = backendClient.runEvaluations(applicationKey.getValue(), live.getValue());
        runButton.setEnabled(true);
        content.removeAll();
        if (!response.successful()) {
            content.add(ViewSupport.errorState(response.error(), runButton));
            return;
        }
        renderRun(response.body());
        refreshHistory();
    }

    private void renderRun(JsonObject run) {
        String runId = JsonValues.text(run, "id", "Run ID not returned");
        VerticalLayout heading = new VerticalLayout();
        heading.setPadding(false);
        heading.setSpacing(false);
        heading.add(ViewSupport.sectionEyebrow("EVALUATION COMPLETED"), new H3("Run #"+runId));
        var modes = new java.util.LinkedHashMap<String,Integer>();
        var notes = new java.util.LinkedHashSet<String>();
        for (var row : JsonValues.objects(JsonValues.array(run,"results"))) {
            var evidence = row.getAsJsonObject("evidence");
            modes.merge(JsonValues.text(evidence,"mode","local"),1,Integer::sum);
            if (evidence.has("groq")) {
                var provider = evidence.getAsJsonObject("groq");
                notes.add(JsonValues.text(provider,"status",JsonValues.text(provider,"model","")));
            }
        }
        modes.forEach((mode,count) -> heading.add(new Span(mode+" · "+count+" cases")));
        notes.forEach(note -> heading.add(new Span(note)));
        if (reviewer) {
            var download = new com.vaadin.flow.component.html.Anchor("/downloads/runs/"+runId,"Export run JSON");
            download.getElement().setAttribute("router-ignore",true);
            download.getElement().setAttribute("download","run-"+runId+".json");
            heading.add(download);
        }
        content.add(ViewSupport.surface(heading));

        content.add(resultPanel("Evaluation evidence", JsonValues.array(run, "results"),
                "Results returned by the selected authorized application."));
    }

    private Component resultPanel(String title, JsonArray source, String description) {
        List<EvaluationResult> results = JsonValues.objects(source).stream().map(EvaluationResult::from).toList();
        VerticalLayout panel = new VerticalLayout();
        panel.setPadding(false);
        panel.setSpacing(false);
        panel.add(ViewSupport.sectionEyebrow("RUN EVIDENCE"), new H3(title), new Paragraph(description));
        if (results.isEmpty()) {
            panel.add(ViewSupport.emptyState("No result rows returned", "The API did not return results for this comparison side.", null));
        } else {
            Grid<EvaluationResult> grid = new Grid<>(EvaluationResult.class, false);
            grid.addClassName("data-grid");
            grid.addColumn(EvaluationResult::caseId).setHeader("Case").setAutoWidth(true);
            grid.addColumn(EvaluationResult::category).setHeader("Category").setFlexGrow(1);
            grid.addComponentColumn(item -> ViewSupport.statusBadge(item.status())).setHeader("Status").setAutoWidth(true);
            grid.addComponentColumn(item -> ViewSupport.statusBadge(item.severity())).setHeader("Risk").setAutoWidth(true);
            grid.addColumn(EvaluationResult::duration).setHeader("Duration").setAutoWidth(true);
            grid.setItems(results);
            grid.setAllRowsVisible(true);
            grid.addItemClickListener(event -> showEvidence(event.getItem()));
            panel.add(grid);
            Span hint = new Span("Select a result to inspect the returned evidence.");
            hint.addClassName("table-hint");
            panel.add(hint);
        }
        return ViewSupport.surface(panel);
    }

    private void showEvidence(EvaluationResult result) {
        Dialog dialog = new Dialog();
        dialog.setWidth("min(760px, 92vw)");
        dialog.addClassName("evidence-dialog");
        VerticalLayout detail = new VerticalLayout();
        detail.add(new H3(result.caseId() + " - " + result.category()));
        detail.add(detailBlock("Expected behaviour", result.expected()));
        detail.add(detailBlock("Actual behaviour", result.actual()));
        detail.add(detailBlock("Evidence", result.evidence()));
        detail.add(detailBlock("Recommended action", result.remediation()));
        Button close = ViewSupport.secondaryButton("Close", VaadinIcon.CLOSE_SMALL);
        close.addClickListener(event -> dialog.close());
        detail.add(close);
        dialog.add(detail);
        dialog.open();
    }

    private Component detailBlock(String label, String text) {
        Div block = new Div();
        block.addClassName("detail-block");
        Span heading = new Span(label);
        heading.addClassName("detail-label");
        Paragraph value = new Paragraph(text);
        value.addClassName("detail-value");
        block.add(heading, value);
        return block;
    }
}
