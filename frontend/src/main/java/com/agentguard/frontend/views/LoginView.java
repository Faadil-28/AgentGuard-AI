package com.agentguard.frontend.views;

import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.security.AuthSession;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

@Route("login")
@PageTitle("Sign in | AgentGuard AI")
public class LoginView extends VerticalLayout {

    private final BackendClient backendClient;
    private final AuthSession authSession;
    private final TextField username = new TextField("Username");
    private final PasswordField password = new PasswordField("Password");
    private final Button signIn = ViewSupport.primaryButton("Sign in to local workspace", VaadinIcon.SIGN_IN);
    private final Span feedback = new Span();

    public LoginView(BackendClient backendClient, AuthSession authSession) {
        this.backendClient = backendClient;
        this.authSession = authSession;
        if (authSession.isAuthenticated()) {
            UI.getCurrent().navigate(DashboardView.class);
            return;
        }
        setSizeFull();
        setPadding(false);
        setSpacing(false);
        setAlignItems(Alignment.CENTER);
        setJustifyContentMode(JustifyContentMode.CENTER);
        addClassName("login-root");

        Div mark = new Div(new Span("AG"));
        mark.addClassNames("brand-mark", "login-mark");
        H1 title = new H1("AgentGuard AI");
        title.addClassName("login-title");
        Paragraph subtitle = new Paragraph("Sign in to the local, authorization-protected security evaluation workspace.");
        subtitle.addClassName("login-subtitle");
        username.setRequired(true);
        username.setValue("admin");
        username.setWidthFull();
        password.setRequired(true);
        password.setWidthFull();
        password.setHelperText("Use the seeded local development credentials configured by the backend.");
        signIn.setWidthFull();
        signIn.addClickListener(event -> authenticate());
        password.addKeyDownListener(com.vaadin.flow.component.Key.ENTER, event -> authenticate());
        feedback.addClassName("login-feedback");

        VerticalLayout card = new VerticalLayout(mark, title, subtitle, username, password, signIn, feedback);
        card.setPadding(true);
        card.setSpacing(true);
        card.setWidth("min(440px, calc(100vw - 32px))");
        card.addClassName("login-card");
        add(card);
    }

    private void authenticate() {
        String enteredUsername = username.getValue() == null ? "" : username.getValue().trim();
        String enteredPassword = password.getValue() == null ? "" : password.getValue();
        if (enteredUsername.isBlank() || enteredPassword.isBlank()) {
            feedback.setText("Enter both a username and password.");
            feedback.addClassName("is-error");
            return;
        }
        signIn.setEnabled(false);
        feedback.setText("Verifying local credentials…");
        feedback.removeClassName("is-error");
        ApiResponse<JsonObject> response = backendClient.login(enteredUsername, enteredPassword);
        signIn.setEnabled(true);
        if (!response.successful()) {
            feedback.setText(response.error());
            feedback.addClassName("is-error");
            password.clear();
            return;
        }
        try {
            authSession.establish(response.body());
            UI.getCurrent().navigate(DashboardView.class);
        } catch (IllegalArgumentException exception) {
            feedback.setText(exception.getMessage());
            feedback.addClassName("is-error");
        }
    }
}
