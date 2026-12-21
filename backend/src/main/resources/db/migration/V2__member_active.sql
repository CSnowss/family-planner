ALTER TABLE members
    ADD COLUMN active         BOOLEAN NOT NULL DEFAULT true,
    ADD COLUMN deactivated_at TIMESTAMPTZ;

DROP INDEX uq_members_email;
CREATE UNIQUE INDEX uq_members_active_email ON members (lower(email)) WHERE active;
