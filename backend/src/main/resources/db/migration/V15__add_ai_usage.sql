-- How many paid AI requests each feature made per UTC day. In the database so that restarting the
-- server doesn't hand out a fresh allowance.
CREATE TABLE ai_usage (
    feature VARCHAR(20) NOT NULL,
    day     DATE        NOT NULL,
    calls   INTEGER     NOT NULL,
    PRIMARY KEY (feature, day)
);
