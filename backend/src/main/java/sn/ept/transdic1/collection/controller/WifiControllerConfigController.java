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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ControllerRequest;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ControllerResponse;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.PassReport;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ProposalResponse;
import sn.ept.transdic1.collection.service.WifiControllerConfigService;

@Tag(
    name = "Contrôleurs Wi-Fi",
    description =
        "Contrôleurs Wi-Fi (UniFi) lus sans agent : état des bornes, clients, occupation des"
            + " canaux, BSSID (ADR 0062). Administration réservée aux administrateurs.")
@RestController
@RequestMapping("/api/v1/wifi/controleurs")
public class WifiControllerConfigController {
  private final WifiControllerConfigService controllers;

  public WifiControllerConfigController(WifiControllerConfigService controllers) {
    this.controllers = controllers;
  }

  @Operation(summary = "Lister les contrôleurs Wi-Fi")
  @GetMapping
  @PreAuthorize("hasRole('ADMIN')")
  List<ControllerResponse> list() {
    return controllers.list();
  }

  @Operation(summary = "Lire un contrôleur Wi-Fi")
  @ApiResponse(responseCode = "404", description = "Contrôleur introuvable", content = @Content)
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('ADMIN')")
  ControllerResponse get(@PathVariable UUID id) {
    return controllers.get(id);
  }

  @Operation(
      summary = "Créer un contrôleur Wi-Fi",
      description =
          "Adresse HTTPS du contrôleur, référence env:NOM de la clé de lecture (jamais la clé),"
              + " clé de redémarrage facultative et distincte, autorité interne facultative.")
  @ApiResponse(responseCode = "400", description = "Réglage invalide", content = @Content)
  @ApiResponse(responseCode = "409", description = "Nom déjà pris sur ce site", content = @Content)
  @PostMapping
  @PreAuthorize("hasRole('ADMIN')")
  @ResponseStatus(HttpStatus.CREATED)
  ControllerResponse create(@Valid @RequestBody ControllerRequest request) {
    return controllers.create(request);
  }

  @Operation(summary = "Modifier un contrôleur Wi-Fi")
  @ApiResponse(responseCode = "404", description = "Contrôleur introuvable", content = @Content)
  @PutMapping("/{id}")
  @PreAuthorize("hasRole('ADMIN')")
  ControllerResponse update(@PathVariable UUID id, @Valid @RequestBody ControllerRequest request) {
    return controllers.update(id, request);
  }

  @Operation(summary = "Supprimer un contrôleur Wi-Fi (les bornes inventoriées restent)")
  @ApiResponse(responseCode = "404", description = "Contrôleur introuvable", content = @Content)
  @DeleteMapping("/{id}")
  @PreAuthorize("hasRole('ADMIN')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void delete(@PathVariable UUID id) {
    controllers.delete(id);
  }

  @Operation(summary = "Essayer la connexion au contrôleur, sans rien écrire")
  @PostMapping("/{id}/test")
  @PreAuthorize("hasRole('ADMIN')")
  PassReport test(@PathVariable UUID id) {
    return controllers.test(id);
  }

  @Operation(summary = "Lancer un passage de collecte tout de suite")
  @PostMapping("/{id}/passage")
  @PreAuthorize("hasRole('ADMIN')")
  PassReport run(@PathVariable UUID id) {
    return controllers.runNow(id);
  }

  @Operation(summary = "Bornes vues par le contrôleur mais absentes de l'inventaire")
  @GetMapping("/{id}/propositions")
  @PreAuthorize("hasRole('ADMIN')")
  List<ProposalResponse> proposals(@PathVariable UUID id) {
    return controllers.proposals(id);
  }
}
