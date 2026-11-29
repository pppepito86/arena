--liquibase formatted sql
--changeset shalamanov:20261129-submission-standings-indexes

-- Composite covering indexes for standings and per-user score aggregations on
-- submission. Without these, standings queries have to touch the clustered
-- index / table pages (bloated by the details LONGTEXT column) instead of
-- scanning a compact secondary index. On MySQL 8.0, CREATE INDEX runs online
-- (ALGORITHM=INPLACE, LOCK=NONE) without rebuilding table data.

CREATE INDEX idx_submission_user_cp_date_pts
ON submission (user_id, competition_problem_id, upload_date, points);

CREATE INDEX idx_submission_cp_user_date_pts
ON submission (competition_problem_id, user_id, upload_date, points);

--rollback DROP INDEX idx_submission_cp_user_date_pts ON submission;
--rollback DROP INDEX idx_submission_user_cp_date_pts ON submission;
