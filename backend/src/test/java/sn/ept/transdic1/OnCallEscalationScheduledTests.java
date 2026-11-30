package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import sn.ept.transdic1.alerting.domain.Alert;
import sn.ept.transdic1.alerting.domain.AlertState;
import sn.ept.transdic1.alerting.domain.AlertType;
import sn.ept.transdic1.alerting.domain.Severity;
import sn.ept.transdic1.alerting.repository.AlertRepository;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;
import sn.ept.transdic1.oncall.domain.OnCallAlertStep;
import sn.ept.transdic1.oncall.domain.OnCallLevel;
import sn.ept.transdic1.oncall.domain.OnCallOutcome;
import sn.ept.transdic1.oncall.repository.OnCallAlertStepRepository;
import sn.ept.transdic1.oncall.service.OnCallEscalationService;

/**
 * Le passage planifié de l'escalade d'astreinte, tel que le lance le planificateur : hors
 * transaction de test. Les autres tests appellent escalateSecondary() depuis une transaction
 * ouverte et ne voyaient pas l'échec (LazyInitializationException sur l'équipement de l'alerte) du
 * vrai passage, répété chaque minute tant qu'une alerte attendait le niveau secondaire.
 */
@SpringBootTest
@ActiveProfiles("test")
class OnCallEscalationScheduledTests {
  @Autowired private OnCallEscalationService chain;
  @Autowired private SiteRepository sites;
  @Autowired private EquipmentRepository equipments;
  @Autowired private AlertRepository alerts;
  @Autowired private OnCallAlertStepRepository steps;
  @Autowired private JdbcTemplate jdbc;

  private Site site;
  private Equipment equipment;
  private Alert alert;

  @BeforeEach
  void data() {
    String unique = UUID.randomUUID().toString();
    Instant opened = Instant.now().minus(1, ChronoUnit.HOURS);
    site = sites.save(new Site("OCS-" + unique.substring(0, 8), "Site du passage d'astreinte"));
    equipment =
        equipments.save(
            new Equipment(
                "OCS-EQ-" + unique,
                "Commutateur en panne",
                "10.237."
                    + (Math.floorMod(unique.hashCode(), 250) + 1)
                    + "."
                    + (Math.floorMod(unique.substring(9).hashCode(), 250) + 1),
                EquipmentType.SWITCH,
                EquipmentStatus.DOWN,
                site));
    alert =
        alerts.save(
            new Alert(
                equipment,
                "ocs-" + unique,
                AlertType.COLLECTION,
                AlertState.OPEN,
                Severity.CRITICAL,
                "Équipement injoignable",
                opened));
    // Le principal a été prévenu à l'ouverture : l'alerte attend le niveau secondaire.
    steps.save(
        new OnCallAlertStep(
            alert.getId(), OnCallLevel.PRIMARY, null, OnCallOutcome.NOTIFIED, opened));
  }

  /** Données réelles (pas de transaction de test) : on les retire pour les autres tests. */
  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM oncall_alert_step WHERE alert_id = ?", alert.getId());
    jdbc.update("DELETE FROM alert_event WHERE alert_id = ?", alert.getId());
    jdbc.update("DELETE FROM alert WHERE id = ?", alert.getId());
    jdbc.update("DELETE FROM equipment WHERE id = ?", equipment.getId());
    jdbc.update("DELETE FROM site WHERE id = ?", site.getId());
  }

  @Test
  void lePassagePlanifieFranchitLeNiveauSecondaire() {
    chain.scheduledCheck();

    assertThat(steps.existsByAlertIdAndLevel(alert.getId(), OnCallLevel.SECONDARY)).isTrue();
  }
}
