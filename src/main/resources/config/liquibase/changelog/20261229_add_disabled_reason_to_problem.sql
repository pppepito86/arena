--liquibase formatted sql
--changeset shalamanov:20261229

ALTER TABLE problem
ADD disabled_reason VARCHAR(1000);

--rollback ALTER TABLE problem DROP COLUMN disabled_reason;
