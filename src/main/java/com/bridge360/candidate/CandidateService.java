package com.bridge360.candidate;

import com.bridge360.access.Actor;

import java.sql.Connection;
import java.sql.SQLException;

public class CandidateService {
    private final CandidateRepository candidateRepository;

    public CandidateService(Connection connection) {
        candidateRepository = new CandidateRepository(connection);
    }

    public Candidate get(Actor actor, long id) throws SQLException {
        return candidateRepository.find(id, false);
    }

}
