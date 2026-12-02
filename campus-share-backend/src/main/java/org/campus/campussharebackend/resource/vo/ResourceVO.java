package org.campus.campussharebackend.resource.vo;

import org.campus.campussharebackend.resource.entity.ResourceRecord;

public record ResourceVO(String resourceId, String name, String location,
                         String resourceType, String unitLabel, boolean enabled,
                         String building, String area, Integer floor) {

    public static ResourceVO from(ResourceRecord record) {
        return new ResourceVO(
                Long.toString(record.getId()),
                record.getName(),
                record.getLocation(),
                record.getResourceType(),
                record.getUnitLabel(),
                record.isEnabled(),
                record.getBuilding(),
                record.getArea(),
                record.getFloor());
    }
}
