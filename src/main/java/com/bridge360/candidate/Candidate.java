package com.bridge360.candidate;

import java.math.BigDecimal;

public record Candidate(long candidateId, String name, String specialization,
                        int experienceYears, BigDecimal salaryExpectation) {
}
