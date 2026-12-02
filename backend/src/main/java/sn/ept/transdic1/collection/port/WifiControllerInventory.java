package sn.ept.transdic1.collection.port;

import java.util.List;

/**
 * Bornes vues par un contrôleur Wi-Fi. Aucune donnée de client : seulement des comptes agrégés.
 *
 * @param accessPoints bornes gérées par le contrôleur, connectées ou non
 */
public record WifiControllerInventory(List<AccessPoint> accessPoints) {

  /**
   * Une borne.
   *
   * @param mac adresse MAC normalisée (aa:bb:cc:dd:ee:ff)
   * @param connected vrai si le contrôleur la voit connectée
   * @param channelUtil2g occupation du canal 2,4 GHz en %, nulle si inconnue
   * @param channelUtil5g occupation du canal 5 GHz en %, nulle si inconnue
   * @param satisfaction note de satisfaction du contrôleur (0-100), nulle si absente
   * @param bssids adresses des réseaux diffusés, normalisées
   */
  public record AccessPoint(
      String mac,
      String ip,
      String name,
      boolean connected,
      int clients,
      Double channelUtil2g,
      Double channelUtil5g,
      Long uptimeSeconds,
      Double satisfaction,
      List<String> bssids) {}
}
