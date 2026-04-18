package com.plainward.jira.epiccloner.service;

import com.atlassian.sal.api.pluginsettings.PluginSettings;
import com.atlassian.sal.api.pluginsettings.PluginSettingsFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;

public class EpicClonerConfigService {

    private static final Logger log = LoggerFactory.getLogger(EpicClonerConfigService.class);
    private static final String PREFIX = "com.plainward.jira.epiccloner:";

    private static final String KEY_COPY_COMMENTS = PREFIX + "default.copy.comments";
    private static final String KEY_RETAIN_DATES = PREFIX + "default.retain.dates";
    private static final String KEY_COPY_ATTACHMENTS = PREFIX + "default.copy.attachments";
    private static final String KEY_TRANSITION_STATUS = PREFIX + "default.transition.status";
    private static final String KEY_EXCLUDED_FIELDS = PREFIX + "excluded.fields";

    private final PluginSettingsFactory pluginSettingsFactory;

    public EpicClonerConfigService(PluginSettingsFactory pluginSettingsFactory) {
        this.pluginSettingsFactory = pluginSettingsFactory;
    }

    private PluginSettings settings() {
        return pluginSettingsFactory.createGlobalSettings();
    }

    private boolean getBool(String key, boolean defaultValue) {
        Object val = settings().get(key);
        if (val == null) return defaultValue;
        return Boolean.parseBoolean(val.toString());
    }

    private void setBool(String key, boolean value) {
        settings().put(key, String.valueOf(value));
    }

    private String getString(String key, String defaultValue) {
        Object val = settings().get(key);
        if (val == null) return defaultValue;
        return val.toString();
    }

    public boolean isCopyCommentsDefault() { return getBool(KEY_COPY_COMMENTS, true); }
    public boolean isRetainDatesDefault() { return getBool(KEY_RETAIN_DATES, true); }
    public boolean isCopyAttachmentsDefault() { return getBool(KEY_COPY_ATTACHMENTS, true); }
    public boolean isTransitionStatusDefault() { return getBool(KEY_TRANSITION_STATUS, true); }
    public String getExcludedFields() { return getString(KEY_EXCLUDED_FIELDS, ""); }

    public Map<String, Object> getSettings() {
        Map<String, Object> map = new HashMap<>();
        map.put("copyComments", isCopyCommentsDefault());
        map.put("retainDates", isRetainDatesDefault());
        map.put("copyAttachments", isCopyAttachmentsDefault());
        map.put("transitionStatus", isTransitionStatusDefault());
        map.put("excludedFields", getExcludedFields());
        return map;
    }

    public void saveSettings(Map<String, Object> settings) {
        if (settings.containsKey("copyComments"))
            setBool(KEY_COPY_COMMENTS, Boolean.parseBoolean(settings.get("copyComments").toString()));
        if (settings.containsKey("retainDates"))
            setBool(KEY_RETAIN_DATES, Boolean.parseBoolean(settings.get("retainDates").toString()));
        if (settings.containsKey("copyAttachments"))
            setBool(KEY_COPY_ATTACHMENTS, Boolean.parseBoolean(settings.get("copyAttachments").toString()));
        if (settings.containsKey("transitionStatus"))
            setBool(KEY_TRANSITION_STATUS, Boolean.parseBoolean(settings.get("transitionStatus").toString()));
        if (settings.containsKey("excludedFields"))
            settings().put(KEY_EXCLUDED_FIELDS, settings.get("excludedFields").toString().trim());
        log.info("[EpicCloner] Settings saved: " + settings);
    }
}
