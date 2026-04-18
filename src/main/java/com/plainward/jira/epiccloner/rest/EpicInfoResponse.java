package com.plainward.jira.epiccloner.rest;

import javax.xml.bind.annotation.XmlAccessType;
import javax.xml.bind.annotation.XmlAccessorType;
import javax.xml.bind.annotation.XmlRootElement;
import java.util.ArrayList;
import java.util.List;

@XmlRootElement
@XmlAccessorType(XmlAccessType.FIELD)
public class EpicInfoResponse {
    private boolean success;
    private String error;

    // Epic info
    private String epicKey;
    private String epicSummary;
    private String epicStatus;
    private String projectKey;
    private String projectName;
    private int commentsCount;
    private int attachmentsCount;

    // Issues in epic
    private List<EpicChildIssue> issues = new ArrayList<>();
    private int totalIssues;

    public EpicInfoResponse() {
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public String getEpicKey() {
        return epicKey;
    }

    public void setEpicKey(String epicKey) {
        this.epicKey = epicKey;
    }

    public String getEpicSummary() {
        return epicSummary;
    }

    public void setEpicSummary(String epicSummary) {
        this.epicSummary = epicSummary;
    }

    public String getEpicStatus() {
        return epicStatus;
    }

    public void setEpicStatus(String epicStatus) {
        this.epicStatus = epicStatus;
    }

    public String getProjectKey() {
        return projectKey;
    }

    public void setProjectKey(String projectKey) {
        this.projectKey = projectKey;
    }

    public String getProjectName() {
        return projectName;
    }

    public void setProjectName(String projectName) {
        this.projectName = projectName;
    }

    public int getCommentsCount() {
        return commentsCount;
    }

    public void setCommentsCount(int commentsCount) {
        this.commentsCount = commentsCount;
    }

    public int getAttachmentsCount() {
        return attachmentsCount;
    }

    public void setAttachmentsCount(int attachmentsCount) {
        this.attachmentsCount = attachmentsCount;
    }

    public List<EpicChildIssue> getIssues() {
        return issues;
    }

    public void setIssues(List<EpicChildIssue> issues) {
        this.issues = issues;
    }

    public void addIssue(EpicChildIssue issue) {
        this.issues.add(issue);
    }

    public int getTotalIssues() {
        return totalIssues;
    }

    public void setTotalIssues(int totalIssues) {
        this.totalIssues = totalIssues;
    }

    @XmlRootElement
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class EpicChildIssue {
        private String key;
        private String summary;
        private String issueType;
        private String status;
        private String assignee;
        private int subtasksCount;
        private int commentsCount;
        private int attachmentsCount;

        public EpicChildIssue() {
        }

        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }

        public String getSummary() {
            return summary;
        }

        public void setSummary(String summary) {
            this.summary = summary;
        }

        public String getIssueType() {
            return issueType;
        }

        public void setIssueType(String issueType) {
            this.issueType = issueType;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public String getAssignee() {
            return assignee;
        }

        public void setAssignee(String assignee) {
            this.assignee = assignee;
        }

        public int getSubtasksCount() {
            return subtasksCount;
        }

        public void setSubtasksCount(int subtasksCount) {
            this.subtasksCount = subtasksCount;
        }

        public int getCommentsCount() {
            return commentsCount;
        }

        public void setCommentsCount(int commentsCount) {
            this.commentsCount = commentsCount;
        }

        public int getAttachmentsCount() {
            return attachmentsCount;
        }

        public void setAttachmentsCount(int attachmentsCount) {
            this.attachmentsCount = attachmentsCount;
        }
    }
}
