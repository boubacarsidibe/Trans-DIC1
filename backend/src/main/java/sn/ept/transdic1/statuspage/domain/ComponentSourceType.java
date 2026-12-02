package sn.ept.transdic1.statuspage.domain;

/**
 * Source supervisée d'un composant : une sonde, un équipement, un site ou une zone Wi-Fi (jamais un
 * nom libre).
 */
public enum ComponentSourceType {
  PROBE,
  EQUIPMENT,
  SITE,
  /** Zone Wi-Fi (ADR 0062) : état lu sur les capteurs de la zone, pas sur le ping des bornes. */
  WIFI_ZONE
}
