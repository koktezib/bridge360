package com.bridge360.vacancy;

import java.math.BigDecimal;
import java.time.Instant;

public record Vacancy(long vacancyId, long companyId, String title, String specialization,
                      int minExperienceYears, BigDecimal salaryBudgetMax, String description,
                      String status, Instant createdAt, Instant closedAt) {
}
