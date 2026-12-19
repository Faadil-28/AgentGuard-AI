package com.agentguard.frontend.views;

import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.*;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.*;

@Route(value="monitoring", layout=MainLayout.class)
@PageTitle("Monitoring | AgentGuard AI")
public class MonitoringView extends VerticalLayout {
    public MonitoringView(BackendClient api) {
        addClassName("view-root");
        setPadding(false);
        var refresh = ViewSupport.secondaryButton("Refresh events",VaadinIcon.REFRESH);
        add(ViewSupport.pageShell("MONITORING","Security events","Latest 100 audit events, newest first. Select a row for recorded metadata.",refresh));
        Grid<JsonObject> grid = new Grid<>();
        grid.addClassName("data-grid");
        for (String field : new String[]{"created_at","actor_user_id","action","resource_type","resource_id","outcome"})
            grid.addColumn(row -> JsonValues.text(row,field,"—")).setHeader(field.replace('_',' ')).setAutoWidth(true);
        grid.setHeight("480px");
        Paragraph details = new Paragraph();
        details.getStyle().set("overflow-wrap","anywhere");
        grid.asSingleSelect().addValueChangeListener(e -> details.setText(e.getValue()==null ? "" : e.getValue().get("metadata").toString()));
        refresh.addClickListener(e -> {
            var response = api.auditEvents();
            if (response.successful()) grid.setItems(JsonValues.objects(response.body()));
            else details.setText(response.error());
        });
        add(ViewSupport.surface(new VerticalLayout(grid,details)));
        refresh.click();
    }
}
