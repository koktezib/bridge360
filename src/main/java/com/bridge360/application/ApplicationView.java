package com.bridge360.application;

import com.bridge360.candidate.Candidate;

public record ApplicationView(long applicationId, String status, Candidate candidate) {
}
