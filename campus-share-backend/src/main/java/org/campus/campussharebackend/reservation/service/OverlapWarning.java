package org.campus.campussharebackend.reservation.service;

public class OverlapWarning extends RuntimeException {
    public final String token;

    public OverlapWarning(String token, String message) {
        super(message);
        this.token = token;
    }
}
