package com.agentguard.frontend.views;

import com.agentguard.frontend.model.Approval;
import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.util.List;

@Route(value = "approvals", layout = MainLayout.class)
@PageTitle("Approvals | AgentGuard AI")
public class ApprovalsView extends VerticalLayout {

    private final BackendClient backendClient;
    private final Button refreshButton = ViewSupport.secondaryButton("Refresh queue", VaadinIcon.REFRESH);
    private final Button reviewButton = ViewSupport.primaryButton("Review selected", VaadinIcon.CHECK);
    private final Div content = new Div();
    private Approval selectedApproval;

    public ApprovalsView(BackendClient backendClient, com.agentguard.frontend.security.AuthSession session) {
        this.backendClient = backendClient;
        setPadding(false);
        setSpacing(false);
        setSizeFull();
        addClassName("view-root");
        content.setWidthFull();
        reviewButton.setVisible(!"ANALYST".equals(session.role()));
        reviewButton.setEnabled(false);
        refreshButton.addClickListener(event -> refresh());
        reviewButton.addClickListener(event -> {
            if (selectedApproval != null) {
                openReview(selectedApproval);
            }
        });
        HorizontalLayout actions = new HorizontalLayout(refreshButton, reviewButton);
        actions.setSpacing(true);
        add(ViewSupport.pageShell("HUMAN REVIEW", "Approval queue for security-sensitive actions",
                "Approve or reject only records supplied by the local API. Decisions remain server-side and are refreshed from the source of truth.",
                actions), content);
        refresh();
    }

    private void refresh() {
        content.removeAll();
        selectedApproval = null;
        reviewButton.setEnabled(false);
        refreshButton.setEnabled(false);
        ApiResponse<JsonArray> response = backendClient.approvals();
        refreshButton.setEnabled(true);
        if (!response.successful()) {
            content.add(ViewSupport.errorState(response.error(), refreshButton));
            return;
        }
        List<Approval> approvals = com.agentguard.frontend.util.JsonValues.objects(response.body()).stream().map(Approval::from).toList();
        if (approvals.isEmpty()) {
            content.add(ViewSupport.emptyState("No approval requests returned", "The local API has no approval records for this workspace.", refreshButton));
            return;
        }
        render(approvals);
    }

    private void render(List<Approval> approvals) {
        Grid<Approval> grid = new Grid<>(Approval.class, false);
        grid.addClassName("data-grid");
        grid.addColumn(Approval::id).setHeader("ID").setAutoWidth(true);
        grid.addColumn(Approval::title).setHeader("Requested action").setFlexGrow(2);
        grid.addComponentColumn(item -> ViewSupport.statusBadge(item.status())).setHeader("Status").setAutoWidth(true);
        grid.addColumn(Approval::requestedAt).setHeader("Requested").setAutoWidth(true);
        grid.addColumn(Approval::decisionNote).setHeader("Decision note").setFlexGrow(1);
        grid.addColumn(Approval::reviewer).setHeader("Reviewer").setAutoWidth(true);
        grid.addColumn(Approval::reviewedAt).setHeader("Reviewed").setAutoWidth(true);
        grid.setItems(approvals);
        grid.setAllRowsVisible(true);
        grid.asSingleSelect().addValueChangeListener(event -> {
            selectedApproval = event.getValue();
            reviewButton.setEnabled(selectedApproval != null && "PENDING".equals(selectedApproval.status()));
        });
        Span hint = new Span("Select an approval request, then open the review action.");
        hint.addClassName("table-hint");
        VerticalLayout panel = new VerticalLayout(grid, hint);
        panel.setPadding(false);
        panel.setSpacing(false);
        content.add(ViewSupport.surface(panel));
    }

    private void openReview(Approval approval) {
        Dialog dialog = new Dialog();
        dialog.setWidth("min(620px, 92vw)");
        dialog.addClassName("evidence-dialog");
        VerticalLayout detail = new VerticalLayout();
        detail.add(new H3(approval.title()));
        detail.add(detailBlock("Request ID", approval.id()));
        detail.add(detailBlock("Current status", approval.status()));
        detail.add(detailBlock("Requested at", approval.requestedAt()));
        detail.add(detailBlock("Decision note", approval.decisionNote()));
        Paragraph explanation = new Paragraph("Approving a finding acknowledges it. Approving a manifest permits one scoped use. Only an independent reviewer may decide.");
        explanation.addClassName("muted-copy");
        detail.add(explanation);

        Button reject = ViewSupport.secondaryButton("Reject", VaadinIcon.CLOSE_SMALL);
        Button approve = ViewSupport.primaryButton("Approve", VaadinIcon.CHECK);
        reject.addClickListener(event -> submitDecision(dialog, approval, "REJECTED"));
        approve.addClickListener(event -> submitDecision(dialog, approval, "APPROVED"));
        detail.add(new HorizontalLayout(reject, approve));
        dialog.add(detail);
        dialog.open();
    }

    private void submitDecision(Dialog dialog, Approval approval, String decision) {
        ApiResponse<JsonObject> response = backendClient.reviewApproval(approval.id(), decision);
        if (!response.successful()) {
            Notification notification = Notification.show(response.error(), 6000, Notification.Position.MIDDLE);
            notification.addThemeVariants(NotificationVariant.LUMO_ERROR);
            return;
        }
        dialog.close();
        Notification notification = Notification.show("The local API accepted the " + decision.toLowerCase() + " decision.", 4000,
                Notification.Position.BOTTOM_START);
        notification.addThemeVariants(NotificationVariant.LUMO_SUCCESS);
        refresh();
    }

    private Div detailBlock(String label, String value) {
        Div block = new Div();
        block.addClassName("detail-block");
        Span heading = new Span(label);
        heading.addClassName("detail-label");
        Span copy = new Span(value);
        copy.addClassName("detail-value");
        block.add(heading, copy);
        return block;
    }
}
