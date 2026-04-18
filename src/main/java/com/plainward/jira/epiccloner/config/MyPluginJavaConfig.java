package com.plainward.jira.epiccloner.config;

import com.atlassian.jira.bc.issue.IssueService;
import com.atlassian.jira.bc.issue.search.SearchService;
import com.atlassian.jira.bc.user.search.UserSearchService;
import com.atlassian.jira.config.ConstantsManager;
import com.atlassian.jira.config.SubTaskManager;
import com.atlassian.jira.issue.CustomFieldManager;
import com.atlassian.jira.issue.IssueFactory;
import com.atlassian.jira.issue.IssueManager;
import com.atlassian.jira.issue.comments.CommentManager;
import com.atlassian.jira.issue.link.IssueLinkManager;
import com.atlassian.jira.issue.watchers.WatcherManager;
import com.atlassian.jira.jql.parser.JqlQueryParser;
import com.atlassian.jira.project.ProjectManager;
import com.atlassian.jira.security.JiraAuthenticationContext;
import com.atlassian.jira.user.util.UserManager;
import com.atlassian.plugins.osgi.javaconfig.configs.beans.ModuleFactoryBean;
import com.atlassian.plugins.osgi.javaconfig.configs.beans.PluginAccessorBean;
import com.atlassian.sal.api.ApplicationProperties;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import com.atlassian.templaterenderer.TemplateRenderer;
import com.atlassian.webresource.api.assembler.PageBuilderService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static com.atlassian.plugins.osgi.javaconfig.OsgiServices.importOsgiService;

@Configuration
@Import({
        ModuleFactoryBean.class,
        PluginAccessorBean.class
})
public class MyPluginJavaConfig {

    @Bean
    public ApplicationProperties applicationProperties() {
        return importOsgiService(ApplicationProperties.class);
    }

    @Bean
    public TemplateRenderer templateRenderer() {
        return importOsgiService(TemplateRenderer.class);
    }

	@Bean
	public PageBuilderService pageBuilderService() {
		return importOsgiService(PageBuilderService.class);
	}

	@Bean
	public UserManager userManager() {
		return importOsgiService(UserManager.class);
	}

	@Bean
	public CustomFieldManager customFieldManager() {
		return importOsgiService(CustomFieldManager.class);
	}

	@Bean
	public IssueManager issueManager() {
		return importOsgiService(IssueManager.class);
	}

	@Bean
	public UserSearchService userSearchService() {
		return importOsgiService(UserSearchService.class);
	}

	@Bean
	public JqlQueryParser jqlQueryParser() {
		return importOsgiService(JqlQueryParser.class);
	}

	@Bean
	public SearchService searchService() {
		return importOsgiService(SearchService.class);
	}

	@Bean
	public ProjectManager projectManager() {
		return importOsgiService(ProjectManager.class);
	}

	@Bean
	public SubTaskManager subTaskManager() {
		return importOsgiService(SubTaskManager.class);
	}

	@Bean
	public IssueFactory issueFactory() {
		return importOsgiService(IssueFactory.class);
	}

	@Bean
	public IssueLinkManager issueLinkManager() {
		return importOsgiService(IssueLinkManager.class);
	}

	@Bean
	public IssueService issueService() {
		return importOsgiService(IssueService.class);
	}

	@Bean
	public ConstantsManager constantsManager() {
		return importOsgiService(ConstantsManager.class);
	}

	@Bean
	public CommentManager commentManager() {
		return importOsgiService(CommentManager.class);
	}

	@Bean
	public WatcherManager watcherManager() {
		return importOsgiService(WatcherManager.class);
	}

	@Bean
	public JiraAuthenticationContext jiraAuthenticationContext() {
		return importOsgiService(JiraAuthenticationContext.class);
	}

	@Bean
	public PluginSettingsFactory pluginSettingsFactory() {
		return importOsgiService(PluginSettingsFactory.class);
	}

}
