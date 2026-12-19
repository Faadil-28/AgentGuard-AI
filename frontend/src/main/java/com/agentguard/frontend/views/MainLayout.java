package com.agentguard.frontend.views;

import com.agentguard.frontend.service.ApiResponse;
import com.agentguard.frontend.service.BackendClient;
import com.agentguard.frontend.security.AuthSession;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.applayout.DrawerToggle;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.menubar.MenuBar;
import com.vaadin.flow.component.contextmenu.MenuItem;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.sidenav.SideNav;
import com.vaadin.flow.component.sidenav.SideNavItem;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;

/** Shared shell for every protected local-dashboard view. */
public class MainLayout extends AppLayout implements BeforeEnterObserver {

    private final BackendClient backendClient;
    private final AuthSession authSession;
    private final Button healthButton;
    private final Span context = new Span();

    public MainLayout(BackendClient backendClient, AuthSession authSession) {
        this.backendClient = backendClient;
        this.authSession = authSession;
        setPrimarySection(Section.DRAWER);
        addToDrawer(buildDrawer());

        DrawerToggle toggle = new DrawerToggle();
        toggle.setAriaLabel("Toggle navigation");

        context.addClassName("topbar-context");
        healthButton = new Button("Checking API", VaadinIcon.CIRCLE.create());
        healthButton.addClassName("health-chip");
        healthButton.setAriaLabel("Refresh local API health");
        healthButton.addClickListener(event -> refreshHealth());

        Button themeButton = new Button("Theme", VaadinIcon.ADJUST.create());
        themeButton.addClassName("theme-toggle");
        themeButton.setAriaLabel("Toggle light and dark theme");
        themeButton.addClickListener(event -> UI.getCurrent().getPage().executeJs("""
                const current = document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light';
                const next = current === 'dark' ? 'light' : 'dark';
                document.documentElement.dataset.theme = next;
                document.documentElement.setAttribute('theme', next);
                localStorage.setItem('agentguard-theme', next);
                """));

        MenuBar profileMenu = new MenuBar();
        profileMenu.addClassName("profile-menu");
        MenuItem profile = profileMenu.addItem(authSession.displayName());
        profile.getSubMenu().addItem("Connection settings", event -> UI.getCurrent().navigate(SettingsView.class));
        profile.getSubMenu().addItem("About this session", event -> UI.getCurrent().getPage().executeJs(
                "window.alert('AgentGuard is running in a local development session.');"));
        profile.getSubMenu().addItem("Sign out", event -> {
            authSession.clear();
            UI.getCurrent().navigate(LoginView.class);
        });

        HorizontalLayout tools = new HorizontalLayout(healthButton, themeButton, profileMenu);
        tools.setSpacing(true);
        tools.setAlignItems(FlexComponent.Alignment.CENTER);
        tools.addClassName("topbar-tools");

        HorizontalLayout navbar = new HorizontalLayout(toggle, context, tools);
        navbar.setWidthFull();
        navbar.setAlignItems(FlexComponent.Alignment.CENTER);
        navbar.expand(context);
        navbar.addClassName("topbar");
        addToNavbar(navbar);

        UI.getCurrent().getPage().executeJs("""
                const saved = localStorage.getItem('agentguard-theme');
                document.documentElement.dataset.theme = saved || 'light';
                document.documentElement.setAttribute('theme', saved || 'light');
                """);
        refreshHealth();
    }

    @Override
    public void beforeEnter(BeforeEnterEvent event) {
        String path = event.getLocation().getPath();
        context.setText("Workspace   /   " + (path.isBlank() ? "Dashboard" : com.agentguard.frontend.util.JsonValues.title(path.replace('-',' '))));
        if (!authSession.isAuthenticated()) {
            event.rerouteTo(LoginView.class);
        }
    }

    private VerticalLayout buildDrawer() {
        Div mark = new Div(new Span("AG"));
        mark.addClassName("brand-mark");
        H1 name = new H1("AgentGuard");
        name.addClassName("brand-name");
        Span descriptor = new Span("AI security platform");
        descriptor.addClassName("brand-descriptor");
        VerticalLayout identity = new VerticalLayout(mark, name, descriptor);
        identity.setSpacing(false);
        identity.setPadding(false);
        identity.addClassName("brand-block");

        SideNav nav = new SideNav();
        nav.addClassName("side-navigation");
        nav.addItem(new SideNavItem("Dashboard", DashboardView.class, VaadinIcon.DASHBOARD.create()));
        nav.addItem(new SideNavItem("Applications", ApplicationsView.class, VaadinIcon.GRID.create()));
        if (!"ANALYST".equals(authSession.role()))
            nav.addItem(new SideNavItem("Monitoring", MonitoringView.class, VaadinIcon.CLOCK.create()));
        nav.addItem(new SideNavItem("Prompt Analyzer", PromptAnalyzerView.class, VaadinIcon.SEARCH.create()));
        nav.addItem(new SideNavItem("Evaluations", EvaluationsView.class, VaadinIcon.CLIPBOARD_CHECK.create()));
        nav.addItem(new SideNavItem("Findings", FindingsView.class, VaadinIcon.WARNING.create()));
        nav.addItem(new SideNavItem("Model Lab", ModelLabView.class, VaadinIcon.CHART.create()));
        nav.addItem(new SideNavItem("Approvals", ApprovalsView.class, VaadinIcon.CHECK_SQUARE.create()));
        if (!"ANALYST".equals(authSession.role())) nav.addItem(new SideNavItem("Reports", ReportsView.class, VaadinIcon.FILE_TEXT.create()));
        nav.addItem(new SideNavItem("Settings", SettingsView.class, VaadinIcon.COG.create()));

        Span localOnly = new Span("LOCAL-FIRST • DEFENSIVE USE");
        localOnly.addClassName("drawer-footnote");
        VerticalLayout drawer = new VerticalLayout(identity, nav, localOnly);
        drawer.setPadding(true);
        drawer.setSpacing(false);
        drawer.setHeightFull();
        drawer.addClassName("app-drawer-content");
        return drawer;
    }

    private void refreshHealth() {
        healthButton.setText("Checking API");
        healthButton.getElement().getClassList().remove("is-online");
        healthButton.getElement().getClassList().remove("is-offline");
        ApiResponse<JsonObject> response = backendClient.health();
        if (!response.successful()) {
            healthButton.setText("API unavailable");
            healthButton.getElement().getClassList().add("is-offline");
            return;
        }
        String status = JsonValues.text(response.body(), "status", "available");
        healthButton.setText(JsonValues.title(status));
        healthButton.getElement().getClassList().add("is-online");
    }
}
