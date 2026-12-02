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

  /**
   * Une borne vue par le contrôleur Wi-Fi : son dernier état ({@code ap.*} de moins de 15 min) et
   * le nombre de capteurs qui y sont associés.
   */
  public record AccessPoint(
      UUID equipmentId,
      String name,
      UUID siteId,
      String siteName,
      String zone,
      Boolean connected,
      Integer clients,
      Double channelUtil2g,
      Double channelUtil5g,
      Long uptimeSeconds,
      Double satisfaction,
      int sensorsAssociated,
      Instant lastMeasureAt) {}

  /** Rapport Wi-Fi d'une période : par zone, la grille de saturation et les coupures. */
  public record Report(
      Instant from,
      Instant to,
      List<ZoneReport> zones,
      List<GridCell> saturation,
      int powerReturns,
      Double meanRecoveryMinutes,
      int notRecovered) {}

  /**
   * Une zone sur la période : part des relevés {@code wifi.ok} en échec (en %), signal médian et
   * nombre de relevés.
   */
  public record ZoneReport(
      String siteName,
      String zone,
      int sensors,
      long samples,
      Double downtimeShare,
      Double signalMedian) {}

  /**
   * Une case de la grille heure × jour (1 = lundi … 7 = dimanche, heure de Dakar) : clients moyens
   * par borne et occupation moyenne du canal.
   */
  public record GridCell(int weekday, int hour, Double clientsAvg, Double channelUtilAvg) {}
}
