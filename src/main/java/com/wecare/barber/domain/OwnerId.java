package com.wecare.barber.domain;

/** The ID a barber sends at sign-up: the number and the photo / PDF of the front (required) and back (optional). */
public record OwnerId(String number, File front, File back) {

    public record File(String contentType, byte[] data) {
    }
}
