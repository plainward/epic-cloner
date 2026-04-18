package com.plainward.jira.epiccloner.rest;

import com.atlassian.jira.component.ComponentAccessor;
import com.atlassian.jira.permission.GlobalPermissionKey;
import com.atlassian.jira.security.GlobalPermissionManager;
import com.atlassian.jira.security.JiraAuthenticationContext;
import com.atlassian.jira.security.groups.GroupManager;
import com.atlassian.jira.user.ApplicationUser;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import com.plainward.jira.epiccloner.service.EpicClonerConfigService;
import org.osgi.framework.BundleContext;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.ws.rs.*;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.util.Map;

@Path("/admin")
public class AdminConfigResource {

    private static final Logger log = LoggerFactory.getLogger(AdminConfigResource.class);
    private volatile EpicClonerConfigService configService;

    private EpicClonerConfigService getConfigService() {
        if (configService == null) {
            try {
                BundleContext ctx = FrameworkUtil.getBundle(getClass()).getBundleContext();
                if (ctx != null) {
                    ServiceReference ref = ctx.getServiceReference(PluginSettingsFactory.class.getName());
                    if (ref != null) {
                        PluginSettingsFactory psf = (PluginSettingsFactory) ctx.getService(ref);
                        if (psf != null) {
                            configService = new EpicClonerConfigService(psf);
                            log.info("[EpicCloner] PluginSettingsFactory resolved via OSGi");
                        }
                    }
                }
            } catch (Exception e) {
                log.debug("[EpicCloner] Could not resolve PluginSettingsFactory: " + e.getMessage());
            }
        }
        return configService;
    }

    private ApplicationUser getCurrentUser() {
        return ComponentAccessor.getJiraAuthenticationContext().getLoggedInUser();
    }

    private boolean isAdmin(ApplicationUser user) {
        GlobalPermissionManager gpm = ComponentAccessor.getGlobalPermissionManager();
        return gpm.hasPermission(GlobalPermissionKey.ADMINISTER, user);
    }

    private boolean hasAccess(ApplicationUser user) {
        if (user == null) return false;
        GlobalPermissionManager gpm = ComponentAccessor.getGlobalPermissionManager();
        GroupManager groupManager = ComponentAccessor.getGroupManager();
        return gpm.hasPermission(GlobalPermissionKey.ADMINISTER, user)
                || groupManager.isUserInGroup(user, "bulk-change-users");
    }

    @GET
    @Path("/settings")
    @Produces({MediaType.APPLICATION_JSON})
    public Response getSettings() {
        ApplicationUser user = getCurrentUser();
        if (user == null) {
            return Response.status(Response.Status.UNAUTHORIZED).entity("Authentication required").build();
        }
        if (!hasAccess(user)) {
            return Response.status(Response.Status.FORBIDDEN).entity("Access denied").build();
        }
        EpicClonerConfigService cs = getConfigService();
        if (cs == null) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).entity("Settings not available").build();
        }
        return Response.ok(cs.getSettings()).build();
    }

    @POST
    @Path("/settings")
    @Consumes({MediaType.APPLICATION_JSON})
    @Produces({MediaType.APPLICATION_JSON})
    public Response saveSettings(Map<String, Object> body) {
        ApplicationUser user = getCurrentUser();
        if (user == null) {
            return Response.status(Response.Status.UNAUTHORIZED).entity("Authentication required").build();
        }
        if (!isAdmin(user)) {
            return Response.status(Response.Status.FORBIDDEN).entity("Administrator access required").build();
        }
        EpicClonerConfigService cs = getConfigService();
        if (cs == null) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).entity("Settings not available").build();
        }
        cs.saveSettings(body);
        return Response.ok(cs.getSettings()).build();
    }
}
