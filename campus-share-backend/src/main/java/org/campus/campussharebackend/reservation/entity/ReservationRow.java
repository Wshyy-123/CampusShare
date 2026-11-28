package org.campus.campussharebackend.reservation.entity;

public class ReservationRow extends ReservationRecord {
    private String courseConflictJson;

    public String getCourseConflictJson() {
        return courseConflictJson;
    }

    public void setCourseConflictJson(String courseConflictJson) {
        this.courseConflictJson = courseConflictJson;
    }


    private String resourceName;
    private String resourceType;
    private String location;
    private String unitLabel;

    public String getResourceName() {
        return resourceName;
    }

    public void setResourceName(String resourceName) {
        this.resourceName = resourceName;
    }

    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(String resourceType) {
        this.resourceType = resourceType;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getUnitLabel() {
        return unitLabel;
    }

    public void setUnitLabel(String unitLabel) {
        this.unitLabel = unitLabel;
    }
}
