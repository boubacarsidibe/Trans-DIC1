package sn.ept.transdic1.collection.port;

import sn.ept.transdic1.inventory.domain.WifiControllerKind;

/**
 * Port vers un contrôleur Wi-Fi (ADR 0062) : lire l'état des bornes, et redémarrer une borne. Le
 * métier (rattachement, mesures, alertes, garde-fous de la relance) ne connaît que ce port :
 * ajouter une marque, c'est écrire une implémentation de plus.
 */
public interface WifiControllerSource {
  WifiControllerKind kind();

  /** Bornes du site du contrôleur, avec la clé de lecture. */
  WifiControllerInventory read(WifiControllerEndpoint endpoint) throws WifiControllerException;

  /**
   * Redémarre une borne, avec la clé de redémarrage seulement. Refusé si elle n'est pas configurée.
   */
  void restart(WifiControllerEndpoint endpoint, String deviceMac) throws WifiControllerException;
}
