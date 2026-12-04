-- Dernière tentative de lecture du voisinage LLDP ou CDP de chaque équipement (ADR 0034, mise à
-- jour du 2026-12-02). Sans elle, un équipement sans voisin ou injoignable n'avait rien pour dater
-- sa dernière lecture et était relu à chaque passage de la tâche, toutes les cinq minutes.
CREATE TABLE lldp_read (
    equipment_id UUID PRIMARY KEY REFERENCES equipment(id) ON DELETE CASCADE,
    read_at TIMESTAMP WITH TIME ZONE NOT NULL,
    -- LLDP ou CDP (protocole qui a rendu des voisins), AUCUN (réponse sans voisin), ECHEC (pas de
    -- réponse SNMP).
    outcome VARCHAR(8) NOT NULL
);
