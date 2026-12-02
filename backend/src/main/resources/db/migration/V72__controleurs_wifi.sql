-- Supervision du Wi-Fi, lot 2 (ADR 0062) : les contrôleurs Wi-Fi (UniFi d'abord) lus sans agent.
-- Les clés d'API ne sont jamais stockées : seulement leur référence env:NOM. La clé de redémarrage
-- est distincte de la clé de lecture, et facultative.
CREATE TABLE wifi_controller (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    site_id UUID NOT NULL REFERENCES site(id) ON DELETE CASCADE,
    kind VARCHAR(16) NOT NULL,
    base_url VARCHAR(255) NOT NULL,
    controller_site VARCHAR(64) NOT NULL DEFAULT 'default',
    read_token_ref VARCHAR(255) NOT NULL,
    restart_token_ref VARCHAR(255),
    ca_certificate TEXT,
    -- L'équipement qui porte l'alerte « contrôleur injoignable », et la VM qui l'héberge.
    equipment_id UUID REFERENCES equipment(id) ON DELETE SET NULL,
    vm_equipment_id UUID REFERENCES equipment(id) ON DELETE SET NULL,
    interval_seconds INTEGER NOT NULL DEFAULT 120,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    auto_restart_after_power_return BOOLEAN NOT NULL DEFAULT FALSE,
    last_run_at TIMESTAMP WITH TIME ZONE,
    last_success_at TIMESTAMP WITH TIME ZONE,
    last_error VARCHAR(500),
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_wifi_controller_kind CHECK (kind IN ('UNIFI')),
    CONSTRAINT ck_wifi_controller_interval CHECK (interval_seconds BETWEEN 60 AND 3600),
    CONSTRAINT uq_wifi_controller_name UNIQUE (site_id, name)
);

-- Bornes vues par un contrôleur mais absentes de l'inventaire : proposées, jamais créées seules.
CREATE TABLE wifi_ap_proposal (
    controller_id UUID NOT NULL REFERENCES wifi_controller(id) ON DELETE CASCADE,
    mac VARCHAR(17) NOT NULL,
    ip VARCHAR(64),
    name VARCHAR(120),
    seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (controller_id, mac)
);
