package sn.ept.transdic1.collection.port;

import java.net.URI;
import java.time.Duration;

/**
 * Où et comment joindre un contrôleur Wi-Fi (ADR 0062). Deux secrets distincts : la clé de lecture,
 * et la clé de redémarrage, seule à pouvoir relancer une borne (nulle si le CRI ne l'a pas créée).
 * Les secrets sont résolus depuis leur référence {@code env:NOM} au moment de l'appel et
 * n'apparaissent jamais dans {@link #toString()}.
 *
 * @param site nom du site dans le contrôleur ({@code default} le plus souvent)
 * @param caCertificatePem autorité acceptée (ou le certificat auto-signé du contrôleur), null pour
 *     les autorités du système ; la vérification n'est jamais désactivée
 */
public record WifiControllerEndpoint(
    URI baseUrl,
    String site,
    String readSecret,
    String restartSecret,
    String caCertificatePem,
    Duration timeout) {

  @Override
  public String toString() {
    return "WifiControllerEndpoint[baseUrl=" + baseUrl + ", site=" + site + "]";
  }
}
