\set ON_ERROR_STOP on
BEGIN;

INSERT INTO vacancies (company_id, title, specialization, min_experience_years, salary_max)
VALUES (1, 'Java-разработчик (демо)', 'Java', 3, 210000)
RETURNING id AS vacancy_id \gset

INSERT INTO candidates (full_name, specialization, experience_years, expected_salary)
VALUES ('Алексей Ким', 'Java', 5, 180000)
RETURNING id AS candidate_id \gset

INSERT INTO applications (vacancy_id, candidate_id, status)
VALUES (:vacancy_id, :candidate_id, 'started')
RETURNING id AS application_id \gset

INSERT INTO application_history (application_id, previous_status, new_status, actor_role, actor_company_id)
VALUES (:application_id, NULL, 'proposed', 'recruiter', NULL),
       (:application_id, 'proposed', 'accepted', 'company', 1),
       (:application_id, 'accepted', 'offer_confirmed', 'company', 1),
       (:application_id, 'offer_confirmed', 'started', 'recruiter', NULL);

INSERT INTO relocation_items (application_id, item_order, title)
VALUES (:application_id, 1, 'разрешение на работу'),
       (:application_id, 2, 'виза'),
       (:application_id, 3, 'жильё'),
       (:application_id, 4, 'первичное обустройство');

COMMIT;
\echo vacancyId=:vacancy_id
