-- Supervision du Wi-Fi, lot 3 (ADR 0062, amendement de l'ADR 0057) : relancer une borne Wi-Fi par
-- son contrôleur. Seule action autorisée sur un équipement réseau ; jamais un commutateur, un
-- routeur ni le contrôleur lui-même.
CREATE TABLE wifi_ap_restart (
    id UUID PRIMARY KEY,
    access_point_id UUID NOT NULL REFERENCES equipment(id) ON DELETE CASCADE,
    controller_id UUID NOT NULL REFERENCES wifi_controller(id) ON DELETE CASCADE,
    site_id UUID NOT NULL REFERENCES site(id) ON DELETE CASCADE,
    review_id UUID REFERENCES wifi_recovery_review(id) ON DELETE SET NULL,
    reason VARCHAR(24) NOT NULL,
    state VARCHAR(24) NOT NULL,
    automatic BOOLEAN NOT NULL DEFAULT FALSE,
    forced_approval BOOLEAN NOT NULL DEFAULT FALSE,
    motive VARCHAR(300),
    requested_by VARCHAR(64) NOT NULL,
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    decided_by VARCHAR(64),
    decided_at TIMESTAMP WITH TIME ZONE,
    sent_at TIMESTAMP WITH TIME ZONE,
    verify_due_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE,
    outcome VARCHAR(500),
    CONSTRAINT ck_wifi_ap_restart_reason CHECK (reason IN ('POWER_RETURN_REVIEW', 'MANUAL')),
    CONSTRAINT ck_wifi_ap_restart_state CHECK (state IN ('PENDING_APPROVAL', 'QUEUED',
        'WAITING_CONTROLLER', 'SENT', 'VERIFIED', 'INEFFECTIVE', 'FAILED', 'REJECTED'))
);
CREATE INDEX idx_wifi_ap_restart_ap ON wifi_ap_restart(access_point_id, requested_at);
CREATE INDEX idx_wifi_ap_restart_open ON wifi_ap_restart(state)
    WHERE state IN ('PENDING_APPROVAL', 'QUEUED', 'WAITING_CONTROLLER', 'SENT');
-- Une seule demande en cours par borne.
CREATE UNIQUE INDEX uq_wifi_ap_restart_one_open ON wifi_ap_restart(access_point_id)
    WHERE state IN ('PENDING_APPROVAL', 'QUEUED', 'WAITING_CONTROLLER', 'SENT');
