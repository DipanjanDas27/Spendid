CREATE TABLE shared_events (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id),
    name varchar(200) NOT NULL CHECK (btrim(name) <> ''),
    description text,
    event_date date CHECK (isfinite(event_date)),
    status varchar(20) NOT NULL DEFAULT 'OPEN' CHECK (status = 'OPEN'),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (user_id, id)
);

CREATE INDEX shared_events_by_owner ON shared_events(user_id, status, created_at DESC);

CREATE TABLE event_participants (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL,
    event_id uuid NOT NULL,
    name varchar(150) NOT NULL CHECK (btrim(name) <> ''),
    contact_reference varchar(255),
    participant_type varchar(20) NOT NULL CHECK (participant_type IN ('OWNER','EXTERNAL')),
    position integer NOT NULL CHECK (position >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK ((participant_type = 'OWNER') = (position = 0)),
    UNIQUE (user_id, event_id, position),
    UNIQUE (user_id, event_id, id),
    FOREIGN KEY (user_id, event_id) REFERENCES shared_events(user_id, id)
);

ALTER TABLE command_receipts DROP CONSTRAINT command_receipts_operation_check,
    ADD CHECK (operation IN (
        'CREATE_ACCOUNT','UPDATE_ACCOUNT','CREATE_CATEGORY','UPDATE_CATEGORY','CREATE_PAYEE','UPDATE_PAYEE',
        'POST_TRANSACTION','CREATE_EVENT','ADD_PARTICIPANT'
    ));
