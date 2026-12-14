CREATE TABLE environments (
    key          text PRIMARY KEY,
    version      bigint NOT NULL DEFAULT 0,
    sdk_key_hash text UNIQUE
);
INSERT INTO environments (key) VALUES ('production'), ('sandbox');

CREATE TABLE flags (
    key         text PRIMARY KEY,
    description text NOT NULL
);

CREATE TABLE flag_configs (
    environment text    NOT NULL REFERENCES environments,
    flag_key    text    NOT NULL REFERENCES flags ON DELETE CASCADE,
    enabled     boolean NOT NULL DEFAULT false,
    rollout     integer NOT NULL DEFAULT 0 CHECK (rollout BETWEEN 0 AND 10000),
    rules       jsonb   NOT NULL DEFAULT '[]',
    version     bigint  NOT NULL DEFAULT 1,
    PRIMARY KEY (environment, flag_key)
);

CREATE TABLE audit_log (
    id          bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    at          timestamptz NOT NULL DEFAULT now(),
    actor       text        NOT NULL,
    action      text        NOT NULL,
    environment text,
    flag_key    text        NOT NULL,
    before      jsonb,
    after       jsonb
);
CREATE INDEX audit_by_environment ON audit_log (environment, id DESC);
