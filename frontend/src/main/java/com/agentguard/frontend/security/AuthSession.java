package com.agentguard.frontend.security;

import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonObject;
import com.vaadin.flow.server.VaadinSession;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

/** Stores a short-lived backend bearer token only in the authenticated Vaadin session. */
@Component
public class AuthSession {

    private static final String TOKEN_KEY = AuthSession.class.getName() + ".token";
    private static final String DISPLAY_NAME_KEY = AuthSession.class.getName() + ".displayName";
    private static final String ROLE_KEY = AuthSession.class.getName() + ".role";

    public boolean isAuthenticated() {
        return token().isPresent();
    }

    public Optional<String> token() {
        Object token = attribute(TOKEN_KEY);
        return token instanceof String value && !value.isBlank() ? Optional.of(value) : Optional.empty();
    }

    public void establish(JsonObject loginResponse) {
        String token = JsonValues.text(loginResponse, "access_token", "");
        if (token.isBlank()) {
            throw new IllegalArgumentException("The login API did not return an access token.");
        }
        VaadinSession session = currentSession();
        session.setAttribute(TOKEN_KEY, token);
        JsonObject user = JsonValues.object(loginResponse, "user");
        session.setAttribute(DISPLAY_NAME_KEY, JsonValues.text(user, "display_name", JsonValues.text(user, "username", "Local operator")));
        session.setAttribute(ROLE_KEY, JsonValues.text(user, "role", ""));
        setHttpAttribute(TOKEN_KEY, token);
        setHttpAttribute(DISPLAY_NAME_KEY, JsonValues.text(user, "display_name", JsonValues.text(user, "username", "Local operator")));
        setHttpAttribute(ROLE_KEY, JsonValues.text(user, "role", ""));
    }

    public String displayName() {
        Object value = attribute(DISPLAY_NAME_KEY);
        return value instanceof String name && !name.isBlank() ? name : "Local operator";
    }

    public String role() {
        Object value = attribute(ROLE_KEY);
        return value instanceof String role ? role : "";
    }

    public void clear() {
        VaadinSession session = VaadinSession.getCurrent();
        if (session != null) {
            session.setAttribute(TOKEN_KEY, null);
            session.setAttribute(DISPLAY_NAME_KEY, null);
            session.setAttribute(ROLE_KEY, null);
        }
        setHttpAttribute(TOKEN_KEY, null);
        setHttpAttribute(DISPLAY_NAME_KEY, null);
        setHttpAttribute(ROLE_KEY, null);
    }

    private VaadinSession currentSession() {
        VaadinSession session = VaadinSession.getCurrent();
        if (session == null) {
            throw new IllegalStateException("No active Vaadin session is available.");
        }
        return session;
    }

    private Object attribute(String name) {
        VaadinSession vaadinSession = VaadinSession.getCurrent();
        if (vaadinSession != null) {
            Object value = vaadinSession.getAttribute(name);
            if (value != null) {
                return value;
            }
        }
        ServletRequestAttributes attributes = servletAttributes();
        return attributes == null || attributes.getRequest().getSession(false) == null ? null
                : attributes.getRequest().getSession(false).getAttribute(name);
    }

    private void setHttpAttribute(String name, Object value) {
        ServletRequestAttributes attributes = servletAttributes();
        if (attributes == null) {
            return;
        }
        if (value == null) {
            attributes.getRequest().getSession().removeAttribute(name);
        } else {
            attributes.getRequest().getSession().setAttribute(name, value);
        }
    }

    private ServletRequestAttributes servletAttributes() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes ? attributes : null;
    }
}
