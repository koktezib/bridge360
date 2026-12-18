package com.bridge360.vacancy;

import com.bridge360.application.ApplicationView;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;

public record VacancyDetails(@JsonUnwrapped Vacancy vacancy, List<ApplicationView> applications) {
}
