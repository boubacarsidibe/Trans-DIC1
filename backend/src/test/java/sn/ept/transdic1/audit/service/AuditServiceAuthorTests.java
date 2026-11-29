package sn.ept.transdic1.audit.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** Auteur écrit au journal d'audit : il tient toujours dans la colonne de 64 caractères. */
class AuditServiceAuthorTests {
  /** Principal d'une machine : son toString, long, servait de nom d'utilisateur. */
  record Machine(String identifier, String detail) {}

  private static void authenticate(Object principal, String role) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                principal, null, List.of(new SimpleGrantedAuthority(role))));
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void anAgentIsWrittenAsAgent() {
    authenticate(new Machine("a".repeat(36), "b".repeat(80)), "ROLE_AGENT");
    assertThat(AuditService.currentUsername()).isEqualTo("agent");
  }

  @Test
  void aProxyAndAnEnrollmentTokenKeepTheirRole() {
    authenticate(new Machine("p", "x".repeat(80)), "ROLE_PROXY");
    assertThat(AuditService.currentUsername()).isEqualTo("proxy");
    authenticate(new Machine("e", "x".repeat(80)), "ROLE_ENROLL");
    assertThat(AuditService.currentUsername()).isEqualTo("enroll");
  }

  @Test
  void aUserKeepsTheirName() {
    authenticate("awa", "ROLE_NOC_OPERATOR");
    assertThat(AuditService.currentUsername()).isEqualTo("awa");
  }

  @Test
  void aNameLongerThanTheColumnIsCut() {
    authenticate("u".repeat(100), "ROLE_VIEWER");
    assertThat(AuditService.currentUsername()).hasSize(64);
  }

  @Test
  void nobodyAuthenticatedGivesNoAuthor() {
    assertThat(AuditService.currentUsername()).isNull();
  }
}
