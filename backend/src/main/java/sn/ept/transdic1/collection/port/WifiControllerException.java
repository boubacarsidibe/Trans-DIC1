package sn.ept.transdic1.collection.port;

import sn.ept.transdic1.collection.port.HypervisorSourceException.Reason;

/**
 * Échec d'un appel à un contrôleur Wi-Fi. Comme pour l'hyperviseur, la raison distingue un
 * contrôleur injoignable (alerte sur le contrôleur, jamais sur les bornes) d'une erreur de
 * configuration (clé, certificat, réponse illisible).
 */
public class WifiControllerException extends Exception {
  private final Reason reason;

  public WifiControllerException(Reason reason, String message) {
    super(message);
    this.reason = reason;
  }

  public WifiControllerException(Reason reason, String message, Throwable cause) {
    super(message, cause);
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }

  /** Vrai si le contrôleur ne répond pas (et non s'il est mal configuré). */
  public boolean meansUnreachable() {
    return reason == Reason.UNREACHABLE || reason == Reason.TIMEOUT;
  }
}
