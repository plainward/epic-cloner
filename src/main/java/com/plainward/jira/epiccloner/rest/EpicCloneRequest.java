package com.plainward.jira.epiccloner.rest;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlRootElement;

@XmlRootElement
@XmlAccessorType(XmlAccessType.FIELD)
public class EpicCloneRequest {
    private String epicKey;
    private boolean copyComments;
    private boolean retainCommentDates;
    private boolean copyAttachments;
    private boolean transitionToOriginalStatus;
    private boolean addClonePrefix;
    private String summaryFind;
    private String summaryReplace;
    private String targetProjectKey;

    public EpicCloneRequest() {
    }

    public String getEpicKey() {
        return epicKey;
    }

    public void setEpicKey(String epicKey) {
        this.epicKey = epicKey;
    }

    public boolean isCopyComments() {
        return copyComments;
    }

    public void setCopyComments(boolean copyComments) {
        this.copyComments = copyComments;
    }

    public boolean isRetainCommentDates() {
        return retainCommentDates;
    }

    public void setRetainCommentDates(boolean retainCommentDates) {
        this.retainCommentDates = retainCommentDates;
    }

    public boolean isCopyAttachments() {
        return copyAttachments;
    }

    public void setCopyAttachments(boolean copyAttachments) {
        this.copyAttachments = copyAttachments;
    }

    public boolean isTransitionToOriginalStatus() {
        return transitionToOriginalStatus;
    }

    public void setTransitionToOriginalStatus(boolean transitionToOriginalStatus) {
        this.transitionToOriginalStatus = transitionToOriginalStatus;
    }

    public boolean isAddClonePrefix() {
        return addClonePrefix;
    }

    public void setAddClonePrefix(boolean addClonePrefix) {
        this.addClonePrefix = addClonePrefix;
    }

    public String getSummaryFind() {
        return summaryFind;
    }

    public void setSummaryFind(String summaryFind) {
        this.summaryFind = summaryFind;
    }

    public String getSummaryReplace() {
        return summaryReplace;
    }

    public void setSummaryReplace(String summaryReplace) {
        this.summaryReplace = summaryReplace;
    }

    public String getTargetProjectKey() {
        return targetProjectKey;
    }

    public void setTargetProjectKey(String targetProjectKey) {
        this.targetProjectKey = targetProjectKey;
    }
}
