package com.bridge360.application;

import java.time.Instant;

public record ApplicationHistory(long id, String previousStatus, String newStatus, String actorRole,
                                 Long actorCompanyId, String note, Instant changedAt) {
}
