package com.agentguard.frontend.views;

import com.agentguard.frontend.security.AuthSession;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.html.*;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.*;
import com.vaadin.flow.component.textfield.*;
import com.vaadin.flow.router.*;
import java.util.*;

@Route(value="applications", layout=MainLayout.class)
@PageTitle("Applications | AgentGuard AI")
public class ApplicationsView extends VerticalLayout {
    private final BackendClient api;
    private final Map<String,JsonObject> profiles = new LinkedHashMap<>();
    private final ComboBox<String> selector = new ComboBox<>("Local profile");
    private final TextField key = new TextField("Application key");
    private final TextField name = new TextField("Name");
    private final TextArea description = new TextArea("Description");
    private final Checkbox active = new Checkbox("Active");
    private final Button save = ViewSupport.primaryButton("Save changes", VaadinIcon.CHECK);
    private final Paragraph result = new Paragraph();
    private final boolean admin;

    public ApplicationsView(BackendClient api, AuthSession session) {
        this.api = api;
        admin = "ADMIN".equals(session.role());
        setPadding(false);
        addClassName("view-root");
        Button create = ViewSupport.secondaryButton("New profile", VaadinIcon.PLUS);
        create.setVisible(admin);
        create.addClickListener(e -> { selector.clear(); showProfile(null); });
        add(ViewSupport.pageShell("APPLICATIONS", "Local application registry",
            "New profiles use protected retrieval. Built-in fixtures are read-only.", create));
        selector.setWidthFull();
        selector.setItemLabelGenerator(k -> profiles.get(k).get("name").getAsString() +
            (profiles.get(k).get("active").getAsBoolean() ? "" : " · Archived"));
        selector.addValueChangeListener(e -> showProfile(e.getValue()));
        name.setWidthFull();
        key.setWidthFull();
        description.setWidthFull();
        save.setVisible(admin);
        save.addClickListener(e -> saveProfile());
        Div fields = new Div(selector, key, name);
        fields.addClassName("profile-fields");
        VerticalLayout panel = new VerticalLayout(fields, description, new HorizontalLayout(active,save));
        panel.setPadding(false);
        add(ViewSupport.surface(panel));
        if ("ANALYST".equals(session.role())) {
            IntegerField id = new IntegerField("Approved request ID");
            id.setMin(1);
            id.setValueChangeMode(com.vaadin.flow.data.value.ValueChangeMode.EAGER);
            Button count = new Button("Count documents", e -> tool("document_count", null));
            Button request = new Button("Request manifest", e -> tool("export_manifest", null));
            Button execute = new Button("Use approval", e -> tool("export_manifest", id.getValue()));
            execute.setEnabled(false);
            id.addValueChangeListener(e -> execute.setEnabled(e.getValue()!=null && e.getValue()>0));
            HorizontalLayout actions = new HorizontalLayout(count, request, id, execute);
            actions.setWrap(true);
            actions.setAlignItems(Alignment.END);
            add(ViewSupport.surface(new VerticalLayout(new H3("Client tools"),
                new Span("A manifest lists only your client’s document IDs. Check Approvals for the review decision."), actions)));
        }
        result.getElement().setAttribute("role","status");
        add(result);
        reload("protected-rag");
    }

    private void reload(String selected) {
        var response = api.applications();
        if (!response.successful()) { result.setText(response.error()); return; }
        selector.clear();
        profiles.clear();
        for (var app : JsonValues.objects(response.body())) profiles.put(app.get("key").getAsString(),app);
        selector.setItems(new ArrayList<>(profiles.keySet()));
        selector.setValue(selected);
    }

    private void showProfile(String value) {
        var app = profiles.get(value);
        boolean fresh = app == null;
        boolean locked = !admin || (!fresh && app.get("builtin").getAsBoolean());
        key.setValue(fresh ? "" : value);
        key.setReadOnly(!fresh || !admin);
        name.setValue(fresh ? "" : app.get("name").getAsString());
        description.setValue(fresh ? "" : app.get("description").getAsString());
        active.setValue(fresh || app.get("active").getAsBoolean());
        active.setEnabled(!locked && !fresh);
        name.setReadOnly(locked);
        description.setReadOnly(locked);
        save.setEnabled(!locked);
        save.setText(fresh ? "Register profile" : "Save changes");
        result.setText("");
    }

    private void saveProfile() {
        String k = key.getValue().trim();
        if (!k.matches("[a-z][a-z0-9-]{1,79}") || name.getValue().isBlank() || description.getValue().isBlank()) {
            result.setText("Enter a name, description and key of 2–80 lowercase letters, digits or hyphens starting with a letter.");
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("name", name.getValue());
        body.addProperty("description", description.getValue());
        if (selector.isEmpty()) body.addProperty("key", k);
        else body.addProperty("active", active.getValue());
        var response = api.saveProfile(selector.getValue(),body);
        if (!response.successful()) { result.setText(response.error()); return; }
        reload(k);
        result.setText("Saved " + k);
    }

    private void tool(String tool, Integer id) {
        if (selector.isEmpty()) { result.setText("Select a profile."); return; }
        var response = api.tool(selector.getValue(), tool, id);
        if (!response.successful()) { result.setText(response.error()); return; }
        var data = response.body();
        if (data.has("count")) result.setText("Authorized documents · " + data.get("count"));
        else if (data.has("approval_id")) result.setText("Pending review · Request " + data.get("approval_id"));
        else result.setText("Document IDs · " + data.get("document_ids"));
    }
}
