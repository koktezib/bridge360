package com.bridge360.application;

import java.time.Instant;

public record ApplicationHistory(long id, long applicationId, String previousStatus, String newStatus, String actorRole,
                                 Long actorCompanyId, String note, Instant changedAt) {
}
