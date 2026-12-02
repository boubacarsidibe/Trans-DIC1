package sn.ept.transdic1.inventory.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import sn.ept.transdic1.inventory.dto.WifiDtos.AccessPoint;
import sn.ept.transdic1.inventory.dto.WifiDtos.Report;
import sn.ept.transdic1.inventory.dto.WifiDtos.Zone;
import sn.ept.transdic1.inventory.service.WifiReportService;
import sn.ept.transdic1.inventory.service.WifiZoneService;

@Tag(
    name = "Wi-Fi",
    description =
        "Qualité du Wi-Fi mesurée par les capteurs posés dans les salles (ADR 0062). Consultation"
            + " pour tous les rôles, limitée aux sites attribués.")
@RestController
@RequestMapping("/api/v1/wifi")
public class WifiController {
  private final WifiZoneService zones;
  private final WifiReportService reports;

  public WifiController(WifiZoneService zones, WifiReportService reports) {
    this.zones = zones;
    this.reports = reports;
  }

  @Operation(summary = "État du Wi-Fi par zone, d'après le dernier relevé de chaque capteur")
  @GetMapping("/zones")
  public List<Zone> zones(@RequestParam(required = false) UUID siteId) {
    return zones.zones(siteId);
  }

  @Operation(summary = "Bornes Wi-Fi : dernier état lu sur le contrôleur et capteurs associés")
  @GetMapping("/bornes")
  public List<AccessPoint> accessPoints(@RequestParam(required = false) UUID siteId) {
    return reports.accessPoints(siteId);
  }

  @Operation(
      summary = "Rapport Wi-Fi de la période",
      description =
          "Par zone, part des relevés sans Wi-Fi et signal médian ; grille heure × jour des clients"
              + " et de l'occupation des canaux ; retours de courant et reprise. Sans dates, les 30"
              + " derniers jours ; 92 jours au plus.")
  @GetMapping("/rapport")
  public Report report(
      @RequestParam(required = false) UUID siteId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          Instant to) {
    return reports.report(siteId, from, to);
  }
}
