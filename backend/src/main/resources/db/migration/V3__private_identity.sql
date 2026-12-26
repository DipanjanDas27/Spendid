-- Provisioned privately by an operator. No application endpoint issues invitations.
CREATE TABLE identity_invitations (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email text NOT NULL CHECK (email = lower(btrim(email)) AND email <> ''),
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL DEFAULT now() + interval '7 days',
    accepted_at timestamptz,
    revoked_at timestamptz,
    CHECK (isfinite(expires_at) AND expires_at > created_at),
    CHECK (accepted_at IS NULL OR (accepted_at >= created_at AND accepted_at < expires_at)),
    CHECK (accepted_at IS NULL OR revoked_at IS NULL)
);

CREATE UNIQUE INDEX one_pending_invitation ON identity_invitations(email)
    WHERE accepted_at IS NULL AND revoked_at IS NULL;

CREATE TABLE external_identities (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL UNIQUE REFERENCES users(id),
    invitation_id uuid NOT NULL UNIQUE REFERENCES identity_invitations(id),
    issuer text NOT NULL CHECK (issuer = 'https://accounts.google.com'),
    subject text NOT NULL CHECK (btrim(subject) <> ''),
    created_at timestamptz NOT NULL DEFAULT now(),
    disabled_at timestamptz,
    UNIQUE (issuer, subject)
);
