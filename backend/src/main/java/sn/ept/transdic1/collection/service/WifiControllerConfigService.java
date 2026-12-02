package sn.ept.transdic1.collection.service;

import java.net.URI;
import java.security.GeneralSecurityException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.audit.service.AuditService;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ControllerRequest;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ControllerResponse;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.PassReport;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ProposalResponse;
import sn.ept.transdic1.collection.hypervisor.ProxmoxHypervisorSource;
import sn.ept.transdic1.collection.probe.ProbeTargetException;
import sn.ept.transdic1.collection.probe.ProbeTargetGuard;
import sn.ept.transdic1.collection.repository.WifiControllerRepository;
import sn.ept.transdic1.collection.repository.WifiControllerRepository.Row;
import sn.ept.transdic1.collection.repository.WifiControllerRepository.Settings;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.common.secret.SecretResolver;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;

/**
 * Administration des contrôleurs Wi-Fi (ADR 0062). Chaque réglage est vérifié avant d'être
 * enregistré : adresse HTTPS acceptée par la garde anti-SSRF, clés en référence {@code env:NOM}
 * (jamais la clé), clé de redémarrage distincte de la clé de lecture, autorité lisible.
 */
@Service
public class WifiControllerConfigService {
  private static final String AUDIT_TARGET = "WIFI_CONTROLLER";
  private static final String NOT_FOUND = "Contrôleur Wi-Fi introuvable";
  private static final Pattern SITE = Pattern.compile("[A-Za-z0-9_-]{1,64}");

  private final WifiControllerRepository controllers;
  private final SiteRepository sites;
  private final EquipmentRepository equipments;
  private final WifiControllerCollectionService collection;
  private final ProbeTargetGuard guard;
  private final AuditService audit;
  private final SiteScope scope;

  public WifiControllerConfigService(
      WifiControllerRepository controllers,
      SiteRepository sites,
      EquipmentRepository equipments,
      WifiControllerCollectionService collection,
      ProbeTargetGuard guard,
      AuditService audit,
      SiteScope scope) {
    this.controllers = controllers;
    this.sites = sites;
    this.equipments = equipments;
    this.collection = collection;
    this.guard = guard;
    this.audit = audit;
    this.scope = scope;
  }

  @Transactional(readOnly = true)
  public List<ControllerResponse> list() {
    var visible = scope.restriction();
    return (visible.isPresent()
            ? controllers.findBySites(List.copyOf(visible.get()))
            : controllers.findAll())
        .stream().map(WifiControllerConfigService::toResponse).toList();
  }

  @Transactional(readOnly = true)
  public ControllerResponse get(UUID id) {
    return toResponse(find(id));
  }

  @Transactional
  public ControllerResponse create(ControllerRequest request) {
    Settings settings = validate(request, null);
    UUID id = UUID.randomUUID();
    controllers.insert(id, settings);
    audit.record("WIFI_CONTROLLER_CREATED", AUDIT_TARGET, id, details(settings));
    return get(id);
  }

  @Transactional
  public ControllerResponse update(UUID id, ControllerRequest request) {
    Row current = find(id);
    if (current.kind() != request.kind()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "La famille d'un contrôleur ne change pas : créez-en un autre.");
    }
    Settings settings = validate(request, id);
    controllers.update(id, settings);
    audit.record("WIFI_CONTROLLER_UPDATED", AUDIT_TARGET, id, details(settings));
    return get(id);
  }

  @Transactional
  public void delete(UUID id) {
    Row current = find(id);
    controllers.delete(id);
    audit.record("WIFI_CONTROLLER_DELETED", AUDIT_TARGET, id, "nom=" + current.name());
  }

  /** Passage immédiat, hors du planning (appels réseau hors transaction). */
  public PassReport runNow(UUID id) {
    find(id);
    PassReport report = collection.pass(id);
    audit.record(
        "WIFI_CONTROLLER_SYNCHRONIZED",
        AUDIT_TARGET,
        id,
        report.ok()
            ? "bornes=" + report.accessPoints() + " proposees=" + report.proposed()
            : "echec=" + report.message());
    return report;
  }

  public PassReport test(UUID id) {
    find(id);
    return collection.test(id);
  }

  @Transactional(readOnly = true)
  public List<ProposalResponse> proposals(UUID id) {
    find(id);
    return controllers.proposals(id).stream()
        .map(p -> new ProposalResponse(p.mac(), p.ip(), p.name(), p.seenAt()))
        .toList();
  }

  // --- Vérifications
  // ------------------------------------------------------------------------------

  private Row find(UUID id) {
    Row row =
        controllers
            .findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND));
    if (scope.restriction().map(ids -> !ids.contains(row.siteId())).orElse(false)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, NOT_FOUND);
    }
    return row;
  }

  private Settings validate(ControllerRequest request, UUID exceptId) {
    scope.requireAssignable(request.siteId());
    if (!sites.existsById(request.siteId())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Site inconnu");
    }
    String name = request.name().trim();
    if (controllers.existsByName(request.siteId(), name, exceptId)) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Un contrôleur de ce nom existe déjà sur ce site");
    }
    URI uri = HypervisorConnectorService.apiUri(request.baseUrl());
    try {
      guard.resolveAll(uri.getHost());
    } catch (ProbeTargetException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
    }
    String controllerSite = blankToNull(request.controllerSite());
    controllerSite = controllerSite == null ? "default" : controllerSite;
    if (!SITE.matcher(controllerSite).matches()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Nom de site du contrôleur invalide (lettres, chiffres, - et _)");
    }
    String readRef = request.readTokenRef().trim();
    String restartRef = blankToNull(request.restartTokenRef());
    if (!SecretResolver.isSupported(readRef)
        || (restartRef != null && !SecretResolver.isSupported(restartRef))) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Référence de clé de la forme env:NOM, jamais la clé elle-même");
    }
    if (readRef.equals(restartRef)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "La clé de redémarrage doit être distincte de la clé de lecture.");
    }
    String pem = blankToNull(request.caCertificate());
    if (pem != null) {
      if (pem.contains("PRIVATE KEY")) {
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST,
            "Seul le certificat de l'autorité est attendu, jamais une clé privée.");
      }
      try {
        ProxmoxHypervisorSource.sslContext(pem);
      } catch (GeneralSecurityException | RuntimeException e) {
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "Certificat d'autorité illisible (PEM attendu)");
      }
    }
    for (UUID equipmentId : new UUID[] {request.equipmentId(), request.vmEquipmentId()}) {
      if (equipmentId != null && !equipments.existsById(equipmentId)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Équipement inconnu");
      }
    }
    boolean autoRestart = Boolean.TRUE.equals(request.autoRestartAfterPowerReturn());
    if (autoRestart && restartRef == null) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "La relance automatique après coupure demande une clé de redémarrage.");
    }
    return new Settings(
        name,
        request.siteId(),
        request.kind(),
        uri.toString(),
        controllerSite,
        readRef,
        restartRef,
        pem,
        request.equipmentId(),
        request.vmEquipmentId(),
        request.intervalSeconds() == null ? 120 : request.intervalSeconds(),
        request.enabled() == null || request.enabled(),
        autoRestart);
  }

  private static String details(Settings s) {
    return "nom="
        + s.name()
        + " url="
        + s.baseUrl()
        + " redemarrage="
        + (s.restartTokenRef() != null)
        + " relanceAuto="
        + s.autoRestartAfterPowerReturn();
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }

  static ControllerResponse toResponse(Row r) {
    return new ControllerResponse(
        r.id(),
        r.name(),
        r.siteId(),
        r.siteName(),
        r.kind(),
        r.baseUrl(),
        r.controllerSite(),
        r.readTokenRef(),
        r.restartTokenRef(),
        r.caCertificate() != null,
        r.equipmentId(),
        r.vmEquipmentId(),
        r.intervalSeconds(),
        r.enabled(),
        r.autoRestartAfterPowerReturn(),
        r.lastRunAt(),
        r.lastSuccessAt(),
        r.lastError(),
        r.consecutiveFailures());
  }
}
