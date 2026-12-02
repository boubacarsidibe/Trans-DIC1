package sn.ept.transdic1.collection.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.RestartRequest;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.RestartResponse;
import sn.ept.transdic1.collection.service.AccessPointRestartService;

@Tag(
    name = "Relance des bornes Wi-Fi",
    description =
        "Relancer une borne Wi-Fi par son contrôleur, sous approbation (ADR 0062, amendement de"
            + " l'ADR 0057). Jamais un commutateur, un routeur ni le contrôleur.")
@RestController
@RequestMapping("/api/v1/wifi")
public class WifiRestartController {
  private final AccessPointRestartService restarts;

  public WifiRestartController(AccessPointRestartService restarts) {
    this.restarts = restarts;
  }

  @Operation(summary = "Demander la relance d'une borne (approbation par un autre administrateur)")
  @ApiResponse(
      responseCode = "409",
      description = "Pas une borne, pas de clé de redémarrage, ou relance déjà en cours",
      content = @Content)
  @PostMapping("/bornes/{id}/relance")
  @PreAuthorize("hasAnyRole('ADMIN', 'NOC_OPERATOR')")
  @ResponseStatus(HttpStatus.CREATED)
  RestartResponse request(@PathVariable UUID id, @Valid @RequestBody RestartRequest request) {
    return restarts.requestManual(id, request.motif());
  }

  @Operation(summary = "Lister les relances de bornes, les plus récentes d'abord")
  @GetMapping("/relances")
  @PreAuthorize("hasAnyRole('ADMIN', 'NOC_OPERATOR')")
  List<RestartResponse> list(@RequestParam(required = false) UUID siteId) {
    return restarts.list(siteId);
  }

  @Operation(summary = "Approuver une relance : l'ordre part au contrôleur")
  @ApiResponse(
      responseCode = "409",
      description = "Demandeur et approbateur identiques",
      content = @Content)
  @PostMapping("/relances/{id}/approbation")
  @PreAuthorize("hasRole('ADMIN')")
  RestartResponse approve(@PathVariable UUID id) {
    return restarts.approve(id);
  }

  @Operation(summary = "Refuser une relance")
  @PostMapping("/relances/{id}/refus")
  @PreAuthorize("hasRole('ADMIN')")
  RestartResponse reject(@PathVariable UUID id) {
    return restarts.reject(id);
  }
}
