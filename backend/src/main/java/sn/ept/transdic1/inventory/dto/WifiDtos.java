package sn.ept.transdic1.inventory.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Vue Wi-Fi (ADR 0062) : état par zone, d'après les capteurs qui y sont posés. */
public final class WifiDtos {
  private WifiDtos() {}

  /** État d'une zone : OK, DEGRADED (au moins un capteur en échec), DOWN (tous), UNKNOWN. */
  public enum ZoneState {
    OK,
    DEGRADED,
    DOWN,
    UNKNOWN
  }

  /**
   * Une zone : nombre de capteurs déclarés, capteurs en échec au dernier relevé, médianes du signal
   * (dBm) et du temps d'obtention d'adresse (ms), pertes maximales (%) et dernier relevé. Les
   * valeurs absentes sont nulles (aucun capteur mesuré dans les 15 dernières minutes).
   */
  public record Zone(
      UUID id,
      UUID siteId,
      String siteName,
      String zone,
      ZoneState state,
      int sensors,
      int sensorsMeasured,
      int sensorsFailing,
      Double signalMedian,
      Double dhcpTimeMedian,
      Double lossMax,
      Instant lastMeasureAt,
      List<Sensor> sensorList) {}

  /** Un capteur de la zone : {@code ok} nul s'il n'a rien mesuré dans les 15 dernières minutes. */
  public record Sensor(UUID id, String name, Boolean ok) {}
}
