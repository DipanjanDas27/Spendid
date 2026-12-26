-- Preserve legacy links for previously provisioned identities. New logins need no invitation.
ALTER TABLE external_identities ALTER COLUMN invitation_id DROP NOT NULL;

CREATE TABLE login_grants (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES external_identities(user_id),
    refresh_id uuid NOT NULL UNIQUE,
    created_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL CHECK (isfinite(expires_at) AND expires_at > created_at),
    revoked_at timestamptz
);
CREATE INDEX grants_by_owner ON login_grants(user_id);
CREATE INDEX grants_by_expiry ON login_grants(expires_at);

-- Re-enabling an account must never reactivate its old tokens.
CREATE FUNCTION revoke_disabled_grants() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE login_grants SET revoked_at = now() WHERE user_id = NEW.user_id AND revoked_at IS NULL;
    RETURN NEW;
END $$;

CREATE TRIGGER disable_logins AFTER UPDATE OF disabled_at ON external_identities
    FOR EACH ROW WHEN (NEW.disabled_at IS NOT NULL) EXECUTE FUNCTION revoke_disabled_grants();
