package com.plainward.jira.epiccloner.servlet;

import com.atlassian.jira.component.ComponentAccessor;
import com.atlassian.jira.permission.GlobalPermissionKey;
import com.atlassian.jira.security.GlobalPermissionManager;
import com.atlassian.jira.security.JiraAuthenticationContext;
import com.atlassian.jira.security.xsrf.XsrfTokenGenerator;
import com.atlassian.jira.user.ApplicationUser;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import com.atlassian.templaterenderer.TemplateRenderer;
import com.atlassian.webresource.api.assembler.PageBuilderService;
import com.plainward.jira.epiccloner.service.EpicClonerConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.inject.Inject;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Map;

public class AdminConfigServlet extends HttpServlet {
    private static final Logger log = LoggerFactory.getLogger(AdminConfigServlet.class);
    private static final String ADMIN_CONFIG_TEMPLATE = "/vm/admin-config.vm";

    private final TemplateRenderer templateRenderer;
    private final PageBuilderService pageBuilderService;
    private final EpicClonerConfigService configService;

    @Inject
    public AdminConfigServlet(
            TemplateRenderer templateRenderer,
            PageBuilderService pageBuilderService,
            PluginSettingsFactory pluginSettingsFactory
    ) {
        this.templateRenderer = templateRenderer;
        this.pageBuilderService = pageBuilderService;
        this.configService = new EpicClonerConfigService(pluginSettingsFactory);
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        ApplicationUser user = getUser();
        if (user == null) {
            redirectToLogin(req, resp);
            return;
        }
        if (!isAdmin(user)) {
            resp.sendError(HttpServletResponse.SC_FORBIDDEN, "Jira Administrator access required.");
            return;
        }

        pageBuilderService.assembler().resources()
                .requireWebResource("com.atlassian.auiplugin:ajs")
                .requireWebResource("com.atlassian.auiplugin:aui-form-validation")
                .requireWebResource("com.atlassian.auiplugin:aui-flag")
                .requireWebResource("com.plainward.jira.epiccloner.epic-cloner:epic-cloner-admin-resources");

        Map<String, Object> context = new HashMap<>();
        context.put("settings", configService.getSettings());
        context.put("saved", req.getParameter("saved") != null);

        XsrfTokenGenerator xsrfTokenGenerator = ComponentAccessor.getComponent(XsrfTokenGenerator.class);
        context.put("atl_token", xsrfTokenGenerator.generateToken(req));

        resp.setContentType("text/html;charset=utf-8");
        templateRenderer.render(ADMIN_CONFIG_TEMPLATE, context, resp.getWriter());
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        ApplicationUser user = getUser();
        if (user == null) {
            resp.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Authentication required.");
            return;
        }
        if (!isAdmin(user)) {
            resp.sendError(HttpServletResponse.SC_FORBIDDEN, "Jira Administrator access required.");
            return;
        }

        XsrfTokenGenerator xsrfTokenGenerator = ComponentAccessor.getComponent(XsrfTokenGenerator.class);
        String token = req.getParameter("atl_token");
        if (!xsrfTokenGenerator.validateToken(req, token)) {
            resp.sendError(HttpServletResponse.SC_FORBIDDEN, "XSRF security token missing or invalid.");
            return;
        }

        Map<String, Object> settings = new HashMap<>();
        settings.put("copyComments", req.getParameter("copyComments") != null);
        settings.put("retainDates", req.getParameter("retainDates") != null);
        settings.put("copyAttachments", req.getParameter("copyAttachments") != null);
        settings.put("transitionStatus", req.getParameter("transitionStatus") != null);
        settings.put("excludedFields", req.getParameter("excludedFields") != null ? req.getParameter("excludedFields") : "");

        configService.saveSettings(settings);
        log.info("[EpicCloner] Admin settings updated by user: " + user.getName());

        resp.sendRedirect(req.getRequestURI() + "?saved");
    }

    private ApplicationUser getUser() {
        JiraAuthenticationContext authContext = ComponentAccessor.getJiraAuthenticationContext();
        return authContext.getLoggedInUser();
    }

    private boolean isAdmin(ApplicationUser user) {
        GlobalPermissionManager permissionManager = ComponentAccessor.getGlobalPermissionManager();
        return permissionManager.hasPermission(GlobalPermissionKey.ADMINISTER, user);
    }

    private void redirectToLogin(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String currentUrl = req.getRequestURL().toString();
        if (req.getQueryString() != null) {
            currentUrl += "?" + req.getQueryString();
        }
        String loginUrl = req.getContextPath() + "/login.jsp?os_destination=" + URLEncoder.encode(currentUrl, "UTF-8");
        resp.sendRedirect(loginUrl);
    }
}
