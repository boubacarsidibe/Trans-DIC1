-- Supervision du Wi-Fi, lot 1 (ADR 0062) : capteurs de qualité, zone, adresse MAC des bornes.

-- Le capteur Wi-Fi devient un type d'équipement.
ALTER TABLE equipment DROP CONSTRAINT equipment_type_check;
ALTER TABLE equipment ADD CONSTRAINT equipment_type_check CHECK (
    equipment_type IN ('SERVER', 'ROUTER', 'SWITCH', 'VIRTUAL_MACHINE', 'WIFI_ACCESS_POINT', 'WIFI_SENSOR')
);

-- Zone dans le site (« Bâtiment A, amphi 2 ») et adresse MAC normalisée (aa:bb:cc:dd:ee:ff).
ALTER TABLE equipment ADD COLUMN zone VARCHAR(120);
ALTER TABLE equipment ADD COLUMN mac_address VARCHAR(17);
ALTER TABLE equipment ADD CONSTRAINT uq_equipment_mac_address UNIQUE (mac_address);
ALTER TABLE equipment ADD CONSTRAINT ck_equipment_mac_address
    CHECK (mac_address IS NULL OR mac_address ~ '^[0-9a-f]{2}(:[0-9a-f]{2}){5}$');
CREATE INDEX idx_equipment_site_zone ON equipment(site_id, zone) WHERE zone IS NOT NULL;

-- BSSID diffusés par chaque borne (remplis par le connecteur de contrôleur, lot 2) : un capteur
-- associé à l'un d'eux est rattaché à la bonne borne.
CREATE TABLE wifi_ap_bssid (
    bssid VARCHAR(17) PRIMARY KEY,
    equipment_id UUID NOT NULL REFERENCES equipment(id) ON DELETE CASCADE,
    seen_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_wifi_ap_bssid_format CHECK (bssid ~ '^[0-9a-f]{2}(:[0-9a-f]{2}){5}$')
);
CREATE INDEX idx_wifi_ap_bssid_equipment ON wifi_ap_bssid(equipment_id);

-- Règles prêtes à l'emploi, inactives, portée « tous les équipements » : seuls les capteurs
-- produisent les mesures wifi.*, une règle activée vaut donc pour tous les capteurs.
INSERT INTO alert_rule (id, name, metric_type, operator, threshold, unit,
                        confirmation_duration_seconds, initial_severity, active, all_equipment)
VALUES
    (gen_random_uuid(), 'Wi-Fi inaccessible depuis la zone', 'wifi.ok', 'LESS_THAN', 100, 'state', 900, 'WARNING', FALSE, TRUE),
    (gen_random_uuid(), 'Signal Wi-Fi faible', 'wifi.signal', 'LESS_THAN', -75, 'dBm', 900, 'WARNING', FALSE, TRUE),
    (gen_random_uuid(), 'Connexion Wi-Fi lente', 'wifi.dhcp.time', 'GREATER_THAN', 5000, 'ms', 900, 'WARNING', FALSE, TRUE),
    (gen_random_uuid(), 'Pertes Wi-Fi élevées', 'wifi.gateway.loss', 'GREATER_THAN', 5, '%', 900, 'WARNING', FALSE, TRUE)
ON CONFLICT (name) DO NOTHING;
