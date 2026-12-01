-- Supprimer un site vide emporte les accès qui le désignent (ADR 0059) : depuis que tout compte non
-- administrateur est limité à ses sites, presque tout site est référencé par site_access et la
-- suppression échouait sur la clé étrangère.
ALTER TABLE site_access DROP CONSTRAINT fk_site_access_site_id;
ALTER TABLE site_access
    ADD CONSTRAINT fk_site_access_site_id FOREIGN KEY (site_id) REFERENCES site (id) ON DELETE CASCADE;
