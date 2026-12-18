package org.campus.campussharebackend.reservation.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

public record CreateReservationRequest(
        @NotBlank String resourceId,
        @NotNull OffsetDateTime startTime,
        @NotNull OffsetDateTime endTime,
        @NotBlank @Size(max = 100) String clientRequestId,
        @Size(max = 64) String overlapConfirmation,
        @Size(max=7) java.util.List<@NotBlank @Size(max=64) String> attendees,
        @Size(max=1400000) String proof) {
    public CreateReservationRequest(String resourceId, OffsetDateTime startTime, OffsetDateTime endTime, String clientRequestId) {
        this(resourceId, startTime, endTime, clientRequestId, null, null, null);
    }
}
