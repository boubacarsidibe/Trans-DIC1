-- Supervision du Wi-Fi, lot 3 (ADR 0062) : détecter le retour du courant sur un site.
-- Un retour de courant = plusieurs équipements du site qui redémarrent dans une courte fenêtre,
-- ou un onduleur qui repasse sur le secteur. Un seul fait par fenêtre, même en plusieurs vagues.
ALTER TABLE site
    ADD COLUMN power_return_reboots INTEGER NOT NULL DEFAULT 3,
    ADD COLUMN power_return_window_minutes INTEGER NOT NULL DEFAULT 10,
    ADD COLUMN power_return_review_minutes INTEGER NOT NULL DEFAULT 10,
    ADD CONSTRAINT ck_site_power_return_reboots CHECK (power_return_reboots BETWEEN 2 AND 100),
    ADD CONSTRAINT ck_site_power_return_window CHECK (power_return_window_minutes BETWEEN 1 AND 120),
    ADD CONSTRAINT ck_site_power_return_review CHECK (power_return_review_minutes BETWEEN 1 AND 120);

-- Signaux bruts (redémarrage d'un équipement, onduleur repassé sur secteur), dédoublonnés.
CREATE TABLE power_signal (
    equipment_id UUID NOT NULL REFERENCES equipment(id) ON DELETE CASCADE,
    site_id UUID NOT NULL REFERENCES site(id) ON DELETE CASCADE,
    kind VARCHAR(8) NOT NULL,
    signalled_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (equipment_id, kind, signalled_at),
    CONSTRAINT ck_power_signal_kind CHECK (kind IN ('REBOOT', 'UPS'))
);
CREATE INDEX idx_power_signal_site_time ON power_signal(site_id, signalled_at);

CREATE TABLE power_return_event (
    id UUID PRIMARY KEY,
    site_id UUID NOT NULL REFERENCES site(id) ON DELETE CASCADE,
    detected_at TIMESTAMP WITH TIME ZONE NOT NULL,
    trigger VARCHAR(16) NOT NULL,
    equipment_count INTEGER NOT NULL,
    review_due_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reviewed_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_power_return_trigger CHECK (trigger IN ('UPS', 'REBOOT_BURST'))
);
CREATE INDEX idx_power_return_site_time ON power_return_event(site_id, detected_at);
CREATE INDEX idx_power_return_due ON power_return_event(review_due_at) WHERE reviewed_at IS NULL;
