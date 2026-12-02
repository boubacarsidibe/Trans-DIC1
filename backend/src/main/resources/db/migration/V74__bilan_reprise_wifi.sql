-- Supervision du Wi-Fi, lot 3 (ADR 0062) : bilan de reprise du Wi-Fi après un retour de courant.
-- Un bilan par fait « retour de courant », une ligne par borne du site.
CREATE TABLE wifi_recovery_review (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE REFERENCES power_return_event(id) ON DELETE CASCADE,
    site_id UUID NOT NULL REFERENCES site(id) ON DELETE CASCADE,
    reviewed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    verdict VARCHAR(16) NOT NULL,
    -- Moment où la dernière borne revenue l'a été (durée de reprise) ; nul si aucune.
    recovered_at TIMESTAMP WITH TIME ZONE,
    alert_id UUID REFERENCES alert(id) ON DELETE SET NULL,
    CONSTRAINT ck_wifi_review_verdict CHECK (verdict IN ('ALL_BACK', 'SOME_SILENT', 'UNKNOWN'))
);
CREATE INDEX idx_wifi_review_site_time ON wifi_recovery_review(site_id, reviewed_at);

CREATE TABLE wifi_recovery_review_ap (
    review_id UUID NOT NULL REFERENCES wifi_recovery_review(id) ON DELETE CASCADE,
    equipment_id UUID NOT NULL REFERENCES equipment(id) ON DELETE CASCADE,
    state VARCHAR(8) NOT NULL,
    back_at TIMESTAMP WITH TIME ZONE,
    PRIMARY KEY (review_id, equipment_id),
    CONSTRAINT ck_wifi_review_ap_state CHECK (state IN ('BACK', 'SILENT', 'UNKNOWN'))
);

-- Règle d'événement réservée, inactive : elle ne correspond à aucun trap ni syslog et ne sert
-- qu'à porter l'alerte « Wi-Fi non revenu après coupure » ouverte par le bilan.
INSERT INTO event_rule (id, name, alert_severity, dedup_window_seconds, active)
VALUES ('6a1f0062-0000-4000-8000-000000000001', 'Wi-Fi non revenu après coupure', 'WARNING', 1800,
        FALSE);
