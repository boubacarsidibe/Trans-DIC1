package sn.ept.transdic1.deployment.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import sn.ept.transdic1.audit.service.AuditService;
import sn.ept.transdic1.deployment.domain.Wave;
import sn.ept.transdic1.deployment.github.WorkflowGateway;

/** La vague production ne part de la plateforme que si l'exploitation l'a explicitement permis. */
class AgentDeploymentServiceTests {
  private final WorkflowGateway gateway = mock(WorkflowGateway.class);
  private final AuditService audit = mock(AuditService.class);

  @Test
  void laProductionEstRefuseeSansAutorisationExplicite() throws Exception {
    when(gateway.configured()).thenReturn(true);
    var service = new AgentDeploymentService(gateway, audit, false);

    assertThatThrownBy(() -> service.launch(Wave.PRODUCTION, null))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("à la main dans GitHub");
    verify(gateway, never()).dispatch(any(), any());
  }

  @Test
  void laProductionPartQuandL_exploitationLAutorise() throws Exception {
    when(gateway.configured()).thenReturn(true);
    var service = new AgentDeploymentService(gateway, audit, true);

    service.launch(Wave.PRODUCTION, "2.3.0");

    verify(gateway).dispatch(Wave.PRODUCTION, "2.3.0");
  }

  @Test
  void leCanariResteLancableSansAutorisation() throws Exception {
    when(gateway.configured()).thenReturn(true);
    var service = new AgentDeploymentService(gateway, audit, false);

    service.launch(Wave.CANARI, null);

    verify(gateway).dispatch(Wave.CANARI, null);
  }
}
