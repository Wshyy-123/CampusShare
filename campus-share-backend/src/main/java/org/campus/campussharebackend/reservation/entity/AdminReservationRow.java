package org.campus.campussharebackend.reservation.entity;

public class AdminReservationRow extends ReservationRow {

    private String userAccount;
    private String userDisplayName;

    public String getUserAccount() {
        return userAccount;
    }

    public void setUserAccount(String userAccount) {
        this.userAccount = userAccount;
    }

    public String getUserDisplayName() {
        return userDisplayName;
    }

    public void setUserDisplayName(String userDisplayName) {
        this.userDisplayName = userDisplayName;
    }
}
