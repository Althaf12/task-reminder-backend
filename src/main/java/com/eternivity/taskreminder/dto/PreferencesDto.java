package com.eternivity.taskreminder.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalTime;

public final class PreferencesDto {

    private PreferencesDto() {}

    /** Any field left out stays as it is. */
    public record PreferencesRequest(@Size(max = 64) String timeZone, Boolean dailyDigest, LocalTime digestTime,
                                     @Pattern(regexp = "[SML]", message = "must be S, M or L") String fontSize,
                                     Boolean reminderEmail) {}

    public record PreferencesView(String timeZone, boolean dailyDigest, LocalTime digestTime, String fontSize,
                                  boolean reminderEmail) {}
}
