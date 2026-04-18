package com.plainward.jira.epiccloner.rest;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlRootElement;
import java.util.ArrayList;
import java.util.List;

@XmlRootElement
@XmlAccessorType(XmlAccessType.FIELD)
public class EpicCloneResult {
    private boolean success;
    private String clonedEpicKey;
    private List<String> clonedIssueKeys = new ArrayList<>();
    private List<String> errors = new ArrayList<>();
    private String message;

    public EpicCloneResult() {
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getClonedEpicKey() {
        return clonedEpicKey;
    }

    public void setClonedEpicKey(String clonedEpicKey) {
        this.clonedEpicKey = clonedEpicKey;
    }

    public List<String> getClonedIssueKeys() {
        return clonedIssueKeys;
    }

    public void setClonedIssueKeys(List<String> clonedIssueKeys) {
        this.clonedIssueKeys = clonedIssueKeys;
    }

    public List<String> getErrors() {
        return errors;
    }

    public void setErrors(List<String> errors) {
        this.errors = errors;
    }

    public void addError(String error) {
        this.errors.add(error);
    }

    public void addClonedIssueKey(String key) {
        this.clonedIssueKeys.add(key);
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
