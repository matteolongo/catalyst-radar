-- Cross-process guard for pipeline runs. Two processes can share one database
-- (the scheduled batch job and an operator's local instance); the in-process
-- flag cannot see the other one, and a run that starts marks the other's
-- RUNNING rows INTERRUPTED. A lease row is taken with one atomic upsert that
-- succeeds only when it is free or expired, renewed while the run lasts, and
-- deleted at the end; a crashed holder's lease simply expires. Times are the
-- database clock, so hosts with skewed clocks agree.
CREATE TABLE pipeline_lease (
    name        VARCHAR(32) PRIMARY KEY,
    holder      VARCHAR(128) NOT NULL,
    acquired_at TIMESTAMPTZ NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL
);
