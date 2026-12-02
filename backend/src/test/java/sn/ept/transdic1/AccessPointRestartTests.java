package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.RestartResponse;
import sn.ept.transdic1.collection.probe.ProbeTargetGuard;
import sn.ept.transdic1.collection.service.AccessPointRestartService;
import sn.ept.transdic1.collection.service.AccessPointRestartService.Reason;
import sn.ept.transdic1.collection.service.HypervisorActionService;
import sn.ept.transdic1.collection.wifi.UnifiControllerSource;
import sn.ept.transdic1.common.scope.SiteScope;
import sn.ept.transdic1.common.secret.SecretResolver;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.domain.WifiControllerKind;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;

/** Relance d'une borne Wi-Fi par son contrôleur (ADR 0062, amendement de l'ADR 0057). */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AccessPointRestartTests {
  @Autowired private AccessPointRestartService service;
  @Autowired private EquipmentRepository equipments;
  @Autowired private SiteRepository sites;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private EntityManager entityManager;
  @MockitoBean private UnifiControllerSource unifi;
  @MockitoBean private ProbeTargetGuard guard;
  @MockitoBean private SecretResolver secrets;
  @MockitoBean private SiteScope scope;
  @MockitoBean private HypervisorActionService vmActions;

  private Site site;
  private UUID controllerId;
  private int counter;

  @BeforeEach
  void setUp() {
    when(scope.restriction()).thenReturn(Optional.empty());
    when(unifi.kind()).thenReturn(WifiControllerKind.UNIFI);
    when(secrets.resolve(any())).thenReturn("cle-0123456789");
    String unique = UUID.randomUUID().toString().substring(0, 8);
    site = sites.saveAndFlush(new Site("AR-" + unique, "Site relance " + unique));
    controllerId = controller(true, 0, null, null);
    as("alice");
  }

  @AfterEach
  void clearUser() {
    SecurityContextHolder.clearContext();
  }

  private static void as(String user) {
    SecurityContextHolder.getContext()
        .setAuthentication(new UsernamePasswordAuthenticationToken(user, "x", List.of()));
  }

  private UUID controller(boolean auto, int failures, UUID equipmentId, UUID vmId) {
    jdbc.update("DELETE FROM wifi_controller WHERE site_id = ?", site.getId());
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO wifi_controller (id, name, site_id, kind, base_url, read_token_ref,"
            + " restart_token_ref, equipment_id, vm_equipment_id, auto_restart_after_power_return,"
            + " consecutive_failures, last_success_at)"
            + " VALUES (?, 'UniFi', ?, 'UNIFI', 'https://unifi.test', 'env:R', 'env:W', ?, ?, ?, ?, ?)",
        id,
        site.getId(),
        equipmentId,
        vmId,
        auto,
        failures,
        Timestamp.from(Instant.now()));
    return id;
  }

  private Equipment equipment(EquipmentType type) {
    counter++;
    var e =
        new Equipment(
            "AR-" + UUID.randomUUID().toString().substring(0, 8),
            "Borne " + counter,
            "198.20.0." + (10 + counter),
            type,
            EquipmentStatus.UP,
            site);
    e.setMacAddress(String.format("aa:bb:cc:dd:%02x:%02x", counter / 256, counter % 256));
    return equipments.saveAndFlush(e);
  }

  private Equipment ap() {
    return equipment(EquipmentType.WIFI_ACCESS_POINT);
  }

  private RestartResponse auto(Equipment ap) {
    return service.request(ap.getId(), Reason.POWER_RETURN_REVIEW, "système", null, null);
  }

  private int count(String sql, Object... args) {
    Integer n = jdbc.queryForObject(sql, Integer.class, args);
    return n == null ? 0 : n;
  }

  @Test
  void refusesSwitchRouterAndController() throws Exception {
    Equipment sw = equipment(EquipmentType.SWITCH);
    Equipment router = equipment(EquipmentType.ROUTER);
    Equipment controllerAp = ap();
    controller(true, 0, controllerAp.getId(), null);

    for (Equipment e : List.of(sw, router, controllerAp)) {
      assertThatThrownBy(() -> service.requestManual(e.getId(), "essai de relance"))
          .isInstanceOfSatisfying(
              ResponseStatusException.class,
              ex -> assertThat(ex.getStatusCode().value()).isEqualTo(409));
    }
    verify(unifi, never()).restart(any(), any());
  }

  @Test
  void manualRequestNeedsApprovalByAnotherAdmin() throws Exception {
    Equipment ap = ap();
    RestartResponse r = service.requestManual(ap.getId(), "borne figée depuis ce matin");
    assertThat(r.state()).isEqualTo("PENDING_APPROVAL");
    verify(unifi, never()).restart(any(), any());

    assertThatThrownBy(() -> service.approve(r.id())).isInstanceOf(ResponseStatusException.class);
    as("bob");
    assertThat(service.approve(r.id()).state()).isEqualTo("SENT");
    verify(unifi).restart(any(), eq(ap.getMacAddress()));
  }

  @Test
  void autoOnlyInPowerReturnReviewWhenEnabled() throws Exception {
    controller(false, 0, null, null);
    assertThat(auto(ap()).state()).isEqualTo("PENDING_APPROVAL");
    controller(true, 0, null, null);
    RestartResponse r = auto(ap());
    assertThat(r.state()).isEqualTo("SENT");
    assertThat(r.automatic()).isTrue();
  }

  @Test
  void verifiedEffectiveWhenApReturns() {
    Equipment ap = ap();
    RestartResponse r = auto(ap);
    jdbc.update(
        "INSERT INTO metric (equipment_id, metric_key, metric_value, unit, quality, collected_at)"
            + " VALUES (?, 'ap.connected', 100, 'state', 'GOOD', ?)",
        ap.getId(),
        Timestamp.from(r.sentAt().plus(2, ChronoUnit.MINUTES)));

    service.verify();

    assertThat(service.get(r.id()).state()).isEqualTo("VERIFIED");
  }

  @Test
  void ineffectiveForcesApprovalAndAlerts() {
    Equipment ap = ap();
    RestartResponse r = auto(ap);
    jdbc.update(
        "UPDATE wifi_ap_restart SET verify_due_at = ? WHERE id = ?",
        Timestamp.from(Instant.now().minus(1, ChronoUnit.MINUTES)),
        r.id());

    service.verify();

    assertThat(service.get(r.id()).state()).isEqualTo("INEFFECTIVE");
    assertThat(
            count(
                "SELECT count(*) FROM alert WHERE equipment_id = ? AND type = 'COLLECTION'"
                    + " AND state = 'OPEN'",
                ap.getId()))
        .isEqualTo(1);
    RestartResponse next = auto(ap);
    assertThat(next.state()).isEqualTo("PENDING_APPROVAL");
    assertThat(next.forcedApproval()).isTrue();
  }

  @Test
  void rateLimitTwoAutomaticPer24h() {
    Equipment ap = ap();
    for (int i = 0; i < 2; i++) {
      jdbc.update(
          "INSERT INTO wifi_ap_restart (id, access_point_id, controller_id, site_id, reason, state,"
              + " automatic, requested_by, requested_at) VALUES (?, ?, ?, ?, 'POWER_RETURN_REVIEW',"
              + " 'VERIFIED', TRUE, 'système', ?)",
          UUID.randomUUID(),
          ap.getId(),
          controllerId,
          site.getId(),
          Timestamp.from(Instant.now().minus(3 + i, ChronoUnit.HOURS)));
    }
    RestartResponse third = auto(ap);
    assertThat(third.state()).isEqualTo("PENDING_APPROVAL");
    assertThat(third.forcedApproval()).isTrue();
  }

  @Test
  void atMostFiveConcurrentPerSite() throws Exception {
    for (int i = 0; i < 6; i++) {
      auto(ap());
    }
    assertThat(
            count(
                "SELECT count(*) FROM wifi_ap_restart WHERE site_id = ? AND state = 'SENT'",
                site.getId()))
        .isEqualTo(5);
    assertThat(
            count(
                "SELECT count(*) FROM wifi_ap_restart WHERE site_id = ? AND state = 'QUEUED'",
                site.getId()))
        .isEqualTo(1);
    verify(unifi, times(5)).restart(any(), any());
  }

  @Test
  void controllerDownWaitsAndPointsToItsVm() throws Exception {
    Equipment vm = equipment(EquipmentType.SERVER);
    controller(true, 3, null, vm.getId());

    RestartResponse r = auto(ap());

    assertThat(r.state()).isEqualTo("WAITING_CONTROLLER");
    assertThat(r.outcome()).contains("VM");
    verify(unifi, never()).restart(any(), any());

    // Le contrôleur répond de nouveau : la borne part.
    jdbc.update(
        "UPDATE wifi_controller SET consecutive_failures = 0 WHERE site_id = ?", site.getId());
    service.dispatch();
    assertThat(service.get(r.id()).state()).isEqualTo("SENT");
  }

  @Test
  void auditRowsWritten() {
    Equipment ap = ap();
    service.requestManual(ap.getId(), "borne figée");
    entityManager.flush();
    assertThat(
            count(
                "SELECT count(*) FROM audit_entry WHERE action = 'AP_RESTART_REQUESTED'"
                    + " AND target_id = ?",
                ap.getId()))
        .isEqualTo(1);
  }
}
