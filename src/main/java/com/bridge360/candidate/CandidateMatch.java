package com.bridge360.candidate;

import com.bridge360.vacancy.Vacancy;

import java.util.List;

public record CandidateMatch(Candidate candidate, int score, List<Criterion> criteria) {
    public static CandidateMatch evaluate(Candidate candidate, Vacancy vacancy) {
        boolean specialization = candidate.specialization().strip()
                .equalsIgnoreCase(vacancy.specialization().strip());
        boolean experience = candidate.experienceYears() >= vacancy.minExperienceYears();
        boolean salary = candidate.salaryExpectation().compareTo(vacancy.salaryBudgetMax()) <= 0;
        var criteria = List.of(
                new Criterion("specialization", specialization ? 1 : 0,
                        candidate.specialization() + " vs " + vacancy.specialization()),
                new Criterion("experience", experience ? 1 : 0,
                        candidate.experienceYears() + " years, required at least " + vacancy.minExperienceYears()),
                new Criterion("salary", salary ? 1 : 0,
                        candidate.salaryExpectation() + ", budget up to " + vacancy.salaryBudgetMax())
        );
        return new CandidateMatch(candidate, criteria.stream().mapToInt(Criterion::points).sum(), criteria);
    }

    public record Criterion(String name, int points, String explanation) {
    }
}
