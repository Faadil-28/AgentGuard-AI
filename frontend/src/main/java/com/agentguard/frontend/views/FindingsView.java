package com.agentguard.frontend.views;

import com.agentguard.frontend.model.Finding;
import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonArray;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Route(value = "findings", layout = MainLayout.class)
@PageTitle("Findings | AgentGuard AI")
public class FindingsView extends VerticalLayout {

    private final BackendClient backendClient;
    private final Button refreshButton = ViewSupport.secondaryButton("Refresh findings", VaadinIcon.REFRESH);
    private final TextField search = new TextField();
    private final ComboBox<String> severity = new ComboBox<>();
    private final Div content = new Div();
    private Grid<Finding> grid;
    private List<Finding> allFindings = List.of();

    public FindingsView(BackendClient backendClient) {
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        content.setWidthFull();
        refreshButton.addClickListener(event -> refresh());

        search.setPlaceholder("Search finding title or evidence");
        search.setPrefixComponent(VaadinIcon.SEARCH.create());
        search.setClearButtonVisible(true);
        search.setValueChangeMode(com.vaadin.flow.data.value.ValueChangeMode.EAGER);
        search.setWidth("min(360px, 100%)");
        search.addValueChangeListener(event -> applyFilters());
        severity.setItems("All", "CRITICAL", "HIGH", "MEDIUM", "LOW");
        severity.setValue("All");
        severity.setWidth("160px");
        severity.addValueChangeListener(event -> applyFilters());

        add(ViewSupport.pageShell("SECURITY FINDINGS", "Triaged evidence with transparent severity",
                "Filter actual findings returned by the local evaluator. Select a row to inspect supporting evidence and remediation.",
                refreshButton), content);
        refresh();
    }

    private void refresh() {
        content.removeAll();
        refreshButton.setEnabled(false);
        ApiResponse<JsonArray> response = backendClient.findings();
        refreshButton.setEnabled(true);
        if (!response.successful()) {
            content.add(ViewSupport.errorState(response.error(), refreshButton));
            return;
        }
        allFindings = JsonValues.objects(response.body()).stream().map(Finding::from).toList();
        render();
    }

    private void render() {
        content.removeAll();
        if (allFindings.isEmpty()) {
            content.add(ViewSupport.emptyState("No security findings returned", "The API has no findings to display for the current workspace.", refreshButton));
            return;
        }
        HorizontalLayout filters = new HorizontalLayout(search, severity);
        filters.setWidthFull();
        filters.setAlignItems(FlexComponent.Alignment.END);
        filters.addClassName("table-filters");
        grid = new Grid<>(Finding.class, false);
        grid.addClassNames("data-grid", "findings-grid");
        grid.addColumn(Finding::id).setHeader("ID").setAutoWidth(true);
        grid.addComponentColumn(item -> ViewSupport.statusBadge(item.severity())).setHeader("Severity").setAutoWidth(true);
        grid.addColumn(Finding::title).setHeader("Finding").setFlexGrow(2);
        grid.addComponentColumn(item -> ViewSupport.statusBadge(item.status())).setHeader("Status").setAutoWidth(true);
        grid.addColumn(Finding::recommendation).setHeader("Recommended remediation").setFlexGrow(2);
        grid.addItemClickListener(event -> { if (event.getItem() != null) showFinding(event.getItem()); });
        applyFilters();
        VerticalLayout panel = new VerticalLayout(filters, grid);
        panel.setPadding(false);
        panel.setSpacing(true);
        content.add(ViewSupport.surface(panel));
    }

    private void applyFilters() {
        if (grid == null) {
            return;
        }
        String query = search.getValue() == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        String selectedSeverity = severity.getValue() == null ? "All" : severity.getValue();
        List<Finding> filtered = new ArrayList<>();
        for (Finding finding : allFindings) {
            boolean matchingSeverity = "All".equals(selectedSeverity) || selectedSeverity.equalsIgnoreCase(finding.severity());
            boolean matchingText = query.isBlank()
                    || finding.title().toLowerCase(Locale.ROOT).contains(query)
                    || finding.evidence().toLowerCase(Locale.ROOT).contains(query)
                    || finding.id().toLowerCase(Locale.ROOT).contains(query);
            if (matchingSeverity && matchingText) {
                filtered.add(finding);
            }
        }
        grid.setItems(filtered);
        grid.setAllRowsVisible(true);
    }

    private void showFinding(Finding finding) {
        Dialog dialog = new Dialog();
        dialog.setWidth("min(760px, 92vw)");
        dialog.addClassName("evidence-dialog");
        VerticalLayout detail = new VerticalLayout();
        HorizontalLayout title = new HorizontalLayout(new H3(finding.id() + " - " + finding.title()), ViewSupport.statusBadge(finding.severity()));
        title.setAlignItems(FlexComponent.Alignment.CENTER);
        detail.add(title);
        detail.add(detailBlock("Status", finding.status()));
        detail.add(detailBlock("Supporting evidence", finding.evidence()));
        detail.add(detailBlock("Recommended remediation", finding.recommendation()));
        Button close = ViewSupport.secondaryButton("Close", VaadinIcon.CLOSE_SMALL);
        close.addClickListener(event -> dialog.close());
        detail.add(close);
        dialog.add(detail);
        dialog.open();
    }

    private Component detailBlock(String label, String value) {
        Div block = new Div();
        block.addClassName("detail-block");
        Span heading = new Span(label);
        heading.addClassName("detail-label");
        Paragraph text = new Paragraph(value);
        text.addClassName("detail-value");
        block.add(heading, text);
        return block;
    }
}
