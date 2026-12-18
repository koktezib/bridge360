ALTER TABLE vacancies
    DROP CONSTRAINT vacancies_min_experience_years_check,
    DROP CONSTRAINT vacancies_salary_max_check,
    DROP CONSTRAINT vacancy_lifecycle,
    ALTER COLUMN salary_max TYPE NUMERIC,
    ALTER COLUMN status SET DEFAULT 'open';

ALTER TABLE candidates
    DROP CONSTRAINT candidates_experience_years_check,
    DROP CONSTRAINT candidates_expected_salary_check,
    ALTER COLUMN expected_salary TYPE NUMERIC;

ALTER TABLE applications
    DROP CONSTRAINT applications_status_check,
    ALTER COLUMN status SET DEFAULT 'proposed';

ALTER TABLE application_history
    DROP CONSTRAINT application_history_previous_status_check,
    DROP CONSTRAINT application_history_new_status_check,
    DROP CONSTRAINT application_history_check,
    DROP CONSTRAINT application_history_check1;

UPDATE vacancies SET status = LOWER(status);

UPDATE applications
SET status = CASE WHEN status = 'HIRED' THEN 'started' ELSE LOWER(status) END;

UPDATE application_history
SET previous_status = CASE WHEN previous_status = 'HIRED' THEN 'started' ELSE LOWER(previous_status) END,
    new_status = CASE WHEN new_status = 'HIRED' THEN 'started' ELSE LOWER(new_status) END,
    actor_role = LOWER(actor_role);

ALTER TABLE vacancies
    ADD CHECK (min_experience_years >= 0),
    ADD CHECK (salary_max > 0 AND salary_max < 'Infinity'::NUMERIC),
    ADD CONSTRAINT vacancy_lifecycle CHECK (
        (status = 'open' AND closed_at IS NULL)
        OR (status = 'closed' AND closed_at IS NOT NULL AND closed_at >= created_at)
    );

ALTER TABLE candidates
    ADD CHECK (experience_years >= 0),
    ADD CHECK (expected_salary > 0 AND expected_salary < 'Infinity'::NUMERIC);

ALTER TABLE applications
    ADD CHECK (status IN ('proposed', 'accepted', 'rejected', 'offer_confirmed', 'started'));

ALTER TABLE application_history
    ADD CHECK (previous_status IN ('proposed', 'accepted', 'rejected', 'offer_confirmed', 'started')),
    ADD CHECK (new_status IN ('proposed', 'accepted', 'rejected', 'offer_confirmed', 'started')),
    ADD CONSTRAINT history_status_change CHECK (previous_status IS NULL OR previous_status <> new_status),
    ADD CONSTRAINT history_actor CHECK (
        (actor_role = 'company' AND actor_company_id IS NOT NULL)
        OR (actor_role = 'recruiter' AND actor_company_id IS NULL)
    );

CREATE FUNCTION check_application_vacancy() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
DECLARE
    vacancy_status vacancies.status%TYPE;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF NEW.vacancy_id IS DISTINCT FROM OLD.vacancy_id THEN
            RAISE EXCEPTION 'Кандидатуру нельзя перенести на другую вакансию' USING ERRCODE = '23514';
        END IF;
        IF NEW.status IS NOT DISTINCT FROM OLD.status THEN
            RETURN NEW;
        END IF;
    END IF;

    -- Синхронизируем изменение кандидатуры с закрытием той же вакансии.
    SELECT status INTO vacancy_status FROM vacancies WHERE id = NEW.vacancy_id FOR UPDATE;
    IF vacancy_status = 'closed' THEN
        RAISE EXCEPTION 'Вакансия уже закрыта' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER application_vacancy_guard
    BEFORE INSERT OR UPDATE OF vacancy_id, status ON applications
    FOR EACH ROW EXECUTE FUNCTION check_application_vacancy();
