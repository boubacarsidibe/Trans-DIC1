package sn.ept.transdic1.support;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.security.domain.AppUser;
import sn.ept.transdic1.security.domain.Role;

/**
 * Depuis l'ADR 0059, un compte sans site ne voit rien. Les tests qui portent sur autre chose que le
 * périmètre donnent ici à leurs comptes les sites existants.
 */
public final class SiteGrants {
  private SiteGrants() {}

  /** Attribue un site créé pendant le test à chaque compte non administrateur qui ne l'a pas. */
  public static void addedSite(EntityManager em, Site site) {
    var accounts =
        em.createQuery(
                "select u from AppUser u where u.role <> :admin and not exists"
                    + " (select 1 from SiteAccess a where a.user = u and a.site = :site)",
                AppUser.class)
            .setParameter("admin", Role.ADMIN)
            .setParameter("site", site)
            .getResultList();
    for (AppUser account : accounts) {
      grant(em, account, site);
    }
  }

  /**
   * Attribue tous les sites existants à chaque compte non administrateur qui n'en a aucun ; un
   * compte déjà limité garde son périmètre.
   *
   * @param simulated noms des utilisateurs simulés ({@code @WithMockUser}, {@code user("noc")}) :
   *     leur compte est créé s'il n'existe pas.
   */
  public static void everySite(EntityManager em, String... simulated) {
    for (String name : simulated) {
      boolean missing =
          em.createQuery("select u from AppUser u where u.username = :n", AppUser.class)
              .setParameter("n", name)
              .getResultList()
              .isEmpty();
      if (missing) {
        em.persist(new AppUser(name, name + "@simulated.test", "x", Role.VIEWER));
      }
    }
    var sites = em.createQuery("select s from Site s", Site.class).getResultList();
    var accounts =
        em.createQuery(
                "select u from AppUser u where u.role <> :admin and not exists"
                    + " (select 1 from SiteAccess a where a.user = u)",
                AppUser.class)
            .setParameter("admin", Role.ADMIN)
            .getResultList();
    for (AppUser account : accounts) {
      for (Site site : sites) {
        grant(em, account, site);
      }
    }
    em.flush();
  }

  /** Par SQL : aucune entité d'accès ne reste dans la session, la suppression d'un site passe. */
  private static void grant(EntityManager em, AppUser account, Site site) {
    em.flush();
    em.createNativeQuery(
            "INSERT INTO site_access (id, user_id, site_id, granted_at) VALUES (?1, ?2, ?3, ?4)")
        .setParameter(1, UUID.randomUUID())
        .setParameter(2, account.getId())
        .setParameter(3, site.getId())
        .setParameter(4, Instant.now())
        .executeUpdate();
  }
}
