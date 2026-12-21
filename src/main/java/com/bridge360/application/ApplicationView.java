package com.bridge360.application;

import com.bridge360.candidate.Candidate;
import com.fasterxml.jackson.annotation.JsonProperty;

public record ApplicationView(long applicationId, long vacancyId, String status, Candidate candidate) {
    @JsonProperty("candidate_id")
    public long candidateId() {
        return candidate.candidateId();
    }
}
