package com.agentguard.frontend.views;

import com.agentguard.frontend.model.Report;
import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.util.List;

@Route(value = "reports", layout = MainLayout.class)
@PageTitle("Reports | AgentGuard AI")
public class ReportsView extends VerticalLayout {

    private final BackendClient backendClient;
    private final Button refresh = ViewSupport.secondaryButton("Refresh reports", VaadinIcon.REFRESH);
    private final Button generate = ViewSupport.primaryButton("Generate assessment", VaadinIcon.FILE_TEXT);
    private final Div content = new Div();

    public ReportsView(BackendClient backendClient) {
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        content.setWidthFull();
        refresh.addClickListener(event -> loadReports());
        generate.addClickListener(event -> generateReport());
        add(ViewSupport.pageShell("ASSESSMENT REPORTS", "Evidence-backed local security reports",
                "Reports compare the newest matching baseline and protected runs. Each assessment includes case outcomes, supporting evidence and remediation.",
                new HorizontalLayout(refresh, generate)), content);
        loadReports();
    }

    private void loadReports() {
        content.removeAll();
        ApiResponse<JsonArray> response = backendClient.reports();
        if (!response.successful()) {
            content.add(ViewSupport.errorState(response.error(), refresh));
            return;
        }
        render(JsonValues.objects(response.body()).stream().map(Report::from).toList());
    }

    private void generateReport() {
        generate.setEnabled(false);
        ApiResponse<JsonObject> response = backendClient.createReport();
        generate.setEnabled(true);
        if (!response.successful()) {
            content.removeAll();
            content.add(ViewSupport.errorState(response.error(), generate));
            return;
        }
        loadReports();
    }

    private void render(List<Report> reports) {
        if (reports.isEmpty()) {
            content.add(ViewSupport.emptyState("No reports returned", "Run an evaluation, then generate a report when the backend has evidence to summarize.", generate));
            return;
        }
        Grid<Report> grid = new Grid<>(Report.class, false);
        grid.addClassName("data-grid");
        grid.addColumn(Report::id).setHeader("Report ID").setAutoWidth(true);
        grid.addColumn(Report::createdAt).setHeader("Created").setFlexGrow(1);
        grid.addComponentColumn(report -> reportLink(report.id())).setHeader("PDF").setAutoWidth(true);
        grid.setItems(reports);
        grid.setAllRowsVisible(true);
        VerticalLayout panel = new VerticalLayout(ViewSupport.sectionEyebrow("REPORT LIBRARY"), new H3("Generated assessments"), grid);
        panel.setPadding(false);
        panel.setSpacing(false);
        content.add(ViewSupport.surface(panel));
    }

    private Component reportLink(String reportId) {
        if (reportId == null || !reportId.matches("\\d+")) {
            return new Span("Download unavailable");
        }
        Anchor anchor = new Anchor("/downloads/" + reportId, "Download PDF");
        anchor.setTarget("_blank");
        anchor.getElement().setAttribute("rel", "noopener noreferrer");
        anchor.addClassName("report-download");
        return anchor;
    }
}
