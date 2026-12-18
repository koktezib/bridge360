DO $$
BEGIN
    -- Заполняем только исходную базу с двумя учебными компаниями.
    IF EXISTS (SELECT 1 FROM vacancies) OR EXISTS (SELECT 1 FROM candidates)
        OR NOT EXISTS (SELECT 1 FROM companies WHERE id = 1 AND name = 'Северный порт')
        OR NOT EXISTS (SELECT 1 FROM companies WHERE id = 2 AND name = 'Маяк') THEN
        RETURN;
    END IF;

    UPDATE companies SET name = 'Альфа' WHERE id = 1;
    UPDATE companies SET name = 'Бета' WHERE id = 2;

    INSERT INTO vacancies (company_id, title, specialization, min_experience_years, salary_max)
    VALUES (1, 'Java-разработчик', 'Java', 3, 200000),
           (2, 'QA-инженер', 'QA', 2, 150000);

    INSERT INTO candidates (full_name, specialization, experience_years, expected_salary)
    VALUES ('Иван', 'Java', 4, 180000),
           ('Анна', 'Java', 1, 190000),
           ('Олег', 'QA', 1, 230000);
END;
$$;
