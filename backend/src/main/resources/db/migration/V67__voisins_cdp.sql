-- Voisins lus par CDP quand un équipement ne parle pas LLDP (ADR 0034, mise à jour du 2026-12-02).
-- Le protocole qui a rapporté le voisin est gardé, pour que l'écran le dise.
ALTER TABLE lldp_neighbour ADD COLUMN protocol VARCHAR(8) NOT NULL DEFAULT 'LLDP';
