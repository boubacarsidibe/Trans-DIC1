-- Supervision du Wi-Fi, lot 1 (ADR 0062) : zones Wi-Fi et composant de page de statut.
-- Une zone existe dès qu'un capteur y est déclaré ; elle reçoit un identifiant stable pour servir de
-- source à un composant public (les sources sont toujours des identifiants, jamais un nom libre).
CREATE TABLE wifi_zone (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    site_id UUID NOT NULL REFERENCES site(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_wifi_zone_site_name UNIQUE (site_id, name)
);

-- Tenue automatique : un capteur créé ou déplacé dans une zone la fait exister. Une zone vidée de
-- ses capteurs est gardée, pour qu'un composant public qui la suit ne disparaisse pas.
CREATE FUNCTION wifi_zone_follow_equipment() RETURNS trigger AS $$
BEGIN
    IF NEW.equipment_type = 'WIFI_SENSOR' AND NEW.zone IS NOT NULL THEN
        INSERT INTO wifi_zone (site_id, name) VALUES (NEW.site_id, NEW.zone)
        ON CONFLICT (site_id, name) DO NOTHING;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_wifi_zone_follow_equipment
    AFTER INSERT OR UPDATE OF zone, site_id, equipment_type ON equipment
    FOR EACH ROW EXECUTE FUNCTION wifi_zone_follow_equipment();

INSERT INTO wifi_zone (site_id, name)
SELECT DISTINCT site_id, zone FROM equipment
WHERE equipment_type = 'WIFI_SENSOR' AND zone IS NOT NULL
ON CONFLICT (site_id, name) DO NOTHING;

ALTER TABLE status_component DROP CONSTRAINT ck_status_component_source;
ALTER TABLE status_component ADD CONSTRAINT ck_status_component_source
    CHECK (source_type IN ('PROBE', 'EQUIPMENT', 'SITE', 'WIFI_ZONE'));
