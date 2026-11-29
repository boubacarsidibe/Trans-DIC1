-- La plateforme s'appelle NetPulse : signature et texte des modeles de notification deja en base.
-- Seul le nom affiche change ; un modele modifie par un administrateur garde le reste de son texte.
UPDATE notification_template
SET subject_template = replace(subject_template, 'Trans-DIC1', 'NetPulse'),
    body_template = replace(body_template, 'Trans-DIC1', 'NetPulse')
WHERE subject_template LIKE '%Trans-DIC1%'
   OR body_template LIKE '%Trans-DIC1%';
