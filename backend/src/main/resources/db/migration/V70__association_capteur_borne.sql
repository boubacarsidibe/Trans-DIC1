-- Supervision du Wi-Fi, lot 1 (ADR 0062) : à quelle borne chaque capteur est associé.
-- Une ligne par capteur, remplacée à chaque instantané ; borne nulle si le BSSID n'est pas reconnu
-- ou si le capteur n'est associé à aucune borne.
CREATE TABLE wifi_sensor_association (
    sensor_id UUID PRIMARY KEY REFERENCES equipment(id) ON DELETE CASCADE,
    access_point_id UUID REFERENCES equipment(id) ON DELETE SET NULL,
    bssid VARCHAR(17),
    ssid VARCHAR(64),
    band VARCHAR(8),
    channel INTEGER,
    observed_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_wifi_sensor_association_ap ON wifi_sensor_association(access_point_id);
