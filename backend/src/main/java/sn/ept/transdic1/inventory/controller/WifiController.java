package sn.ept.transdic1.inventory.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import sn.ept.transdic1.inventory.dto.WifiDtos.Zone;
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

  public WifiController(WifiZoneService zones) {
    this.zones = zones;
  }

  @Operation(summary = "État du Wi-Fi par zone, d'après le dernier relevé de chaque capteur")
  @GetMapping("/zones")
  public List<Zone> zones(@RequestParam(required = false) UUID siteId) {
    return zones.zones(siteId);
  }
}
