package sn.ept.transdic1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import sn.ept.transdic1.collection.repository.HypervisorLinkRepository;
import sn.ept.transdic1.inventory.domain.Equipment;
import sn.ept.transdic1.inventory.domain.EquipmentStatus;
import sn.ept.transdic1.inventory.domain.EquipmentType;
import sn.ept.transdic1.inventory.domain.Site;
import sn.ept.transdic1.inventory.repository.EquipmentRepository;
import sn.ept.transdic1.inventory.repository.SiteRepository;
import sn.ept.transdic1.security.domain.AppUser;
import sn.ept.transdic1.security.domain.Role;
import sn.ept.transdic1.security.repository.UserRepository;
import sn.ept.transdic1.support.SiteGrants;

/** Topologie : liens, refus des boucles, impact d'une panne en aval, droits. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TopologyTests {
  private static final String PASSWORD = "Mot-de-passe-test-123";

  @Autowired private jakarta.persistence.EntityManager grantsEm;
  @Autowired private MockMvc mockMvc;
  @Autowired private UserRepository users;
  @Autowired private PasswordEncoder encoder;
  @Autowired private SiteRepository sites;
  @Autowired private EquipmentRepository equipments;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private HypervisorLinkRepository hypervisorLinks;

  private String admin;
  private String viewer;
  private Site site;
  private Equipment core;
  private Equipment sw;
  private Equipment server;
  private Equipment vm;

  @BeforeEach
  void data() throws Exception {
    String suffix = UUID.randomUUID().toString().substring(0, 8);
    users.save(
        new AppUser(
            "adm-" + suffix,
            "adm-" + suffix + "@example.test",
            encoder.encode(PASSWORD),
            Role.ADMIN));
    users.save(
        new AppUser(
            "vwr-" + suffix,
            "vwr-" + suffix + "@example.test",
            encoder.encode(PASSWORD),
            Role.VIEWER));
    admin = login("adm-" + suffix);
    viewer = login("vwr-" + suffix);
    site = sites.save(new Site("TOP-" + suffix, "Site topologie"));
    core = equipment("Cœur", EquipmentType.ROUTER);
    sw = equipment("Commutateur", EquipmentType.SWITCH);
    server = equipment("Serveur", EquipmentType.SERVER);
    vm = equipment("Machine virtuelle", EquipmentType.VIRTUAL_MACHINE);
    SiteGrants.everySite(grantsEm);
  }

  private String login(String username) throws Exception {
    var body =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"username\":\"" + username + "\",\"password\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.accessToken");
  }

  private Equipment equipment(String name, EquipmentType type) {
    String unique = UUID.randomUUID().toString();
    var created =
        equipments.save(
            new Equipment(
                "TOP-EQ-" + unique,
                name,
                "10.232."
                    + (Math.floorMod(unique.hashCode(), 250) + 1)
                    + "."
                    + (Math.floorMod(unique.substring(9).hashCode(), 250) + 1),
                type,
                EquipmentStatus.UP,
                site));
    equipments.flush();
    return created;
  }

  private ResultActions link(String jwt, Equipment child, Equipment upstream) throws Exception {
    return mockMvc.perform(
        post("/api/v1/topologie/liens")
            .header("Authorization", "Bearer " + jwt)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"equipmentId\":\""
                    + child.getId()
                    + "\",\"upstreamId\":\""
                    + upstream.getId()
                    + "\"}"));
  }

  @Test
  void laPanneDUnAmontRendInjoignablesTousLesEquipementsEnAval() throws Exception {
    link(admin, sw, core).andExpect(status().isCreated());
    link(admin, server, sw).andExpect(status().isCreated());
    link(admin, vm, server).andExpect(status().isCreated());

    mockMvc
        .perform(
            get("/api/v1/topologie/impact/" + core.getId())
                .header("Authorization", "Bearer " + viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.dependents.length()").value(3))
        .andExpect(jsonPath("$.dependents[0].name").value("Commutateur"))
        .andExpect(jsonPath("$.dependents[2].name").value("Machine virtuelle"));
    mockMvc
        .perform(
            get("/api/v1/topologie/impact/" + vm.getId())
                .header("Authorization", "Bearer " + viewer))
        .andExpect(jsonPath("$.dependents.length()").value(0));
    mockMvc
        .perform(get("/api/v1/topologie").header("Authorization", "Bearer " + viewer))
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$.links[?(@.equipmentId=='" + vm.getId() + "')].upstreamId")
                .value(server.getId().toString()));
  }

  @Test
  void lesBouclesLesDoublonsEtLesLiensVersSoiSontRefuses() throws Exception {
    link(admin, sw, core).andExpect(status().isCreated());
    link(admin, server, sw).andExpect(status().isCreated());

    link(admin, sw, sw).andExpect(status().isBadRequest());
    link(admin, core, server).andExpect(status().isConflict());
    // En dernier : le doublon est refusé par la base, ce qui rend la transaction du test
    // inutilisable, or chaque requête authentifiée relit l'état du compte (FEAT-01).
    link(admin, sw, core).andExpect(status().isConflict());
  }

  /** Une ligne de voisinage LLDP, comme la collecte l'écrit ; {@code sees} nul : voisin inconnu. */
  private void lldp(Equipment on, Equipment sees, Instant at) {
    jdbc.update(
        "INSERT INTO lldp_neighbour(id, equipment_id, local_port_index, remote_chassis_id,"
            + " remote_port_id, matched_equipment_id, first_seen_at, last_seen_at)"
            + " VALUES (?, ?, 1, ?, 'p1', ?, ?, ?)",
        UUID.randomUUID(),
        on.getId(),
        "chassis-" + UUID.randomUUID(),
        sees == null ? null : sees.getId(),
        Timestamp.from(at),
        Timestamp.from(at));
  }

  private String lldpStatusOf(Equipment child) {
    return "$.links[?(@.equipmentId=='" + child.getId() + "')].lldp";
  }

  @Test
  void leGrapheDitSiLldpConfirmeOuNonChaqueLien() throws Exception {
    link(admin, sw, core).andExpect(status().isCreated());
    link(admin, server, sw).andExpect(status().isCreated());
    link(admin, vm, server).andExpect(status().isCreated());
    Instant now = Instant.now();
    // Le commutateur voit le cœur au bout d'un port : le lien est confirmé.
    lldp(sw, core, now);
    // Le serveur parle LLDP mais ne voit pas le commutateur, qui ne le voit pas non plus.
    lldp(server, null, now);
    // La machine virtuelle n'a aucune lecture : on ne peut rien en dire.

    mockMvc
        .perform(get("/api/v1/topologie").header("Authorization", "Bearer " + viewer))
        .andExpect(status().isOk())
        .andExpect(jsonPath(lldpStatusOf(sw)).value("CONFIRME"))
        .andExpect(jsonPath(lldpStatusOf(server)).value("NON_REVU"))
        .andExpect(jsonPath(lldpStatusOf(vm)).value("INCONNU"));
  }

  @Test
  void uneLectureLldpAncienneNeConfirmeNiNeContreditUnLien() throws Exception {
    link(admin, sw, core).andExpect(status().isCreated());
    Instant old = Instant.now().minus(Duration.ofHours(5));
    lldp(sw, core, old);
    lldp(core, null, old);

    mockMvc
        .perform(get("/api/v1/topologie").header("Authorization", "Bearer " + viewer))
        .andExpect(jsonPath(lldpStatusOf(sw)).value("INCONNU"));
  }

  @Test
  void unLienDHyperviseurQuiFeraitUneBoucleEstRefuse() throws Exception {
    link(admin, sw, core).andExpect(status().isCreated());
    link(admin, server, sw).andExpect(status().isCreated());

    // Le cœur « hébergé » par le serveur, qui dépend déjà de lui : refusé.
    assertThat(hypervisorLinks.link(core.getId(), server.getId())).isFalse();
    // Une vraie machine virtuelle sur le serveur : accepté.
    assertThat(hypervisorLinks.link(vm.getId(), server.getId())).isTrue();

    Integer loops =
        jdbc.queryForObject(
            "SELECT count(*) FROM equipment_link WHERE equipment_id = ? AND upstream_id = ?",
            Integer.class,
            core.getId(),
            server.getId());
    assertThat(loops).isZero();
  }

  @Test
  void seulUnAdministrateurModifieLesLiens() throws Exception {
    link(viewer, sw, core).andExpect(status().isForbidden());
    String id =
        JsonPath.read(link(admin, sw, core).andReturn().getResponse().getContentAsString(), "$.id");
    mockMvc
        .perform(
            delete("/api/v1/topologie/liens/" + id).header("Authorization", "Bearer " + viewer))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(delete("/api/v1/topologie/liens/" + id).header("Authorization", "Bearer " + admin))
        .andExpect(status().isNoContent());
    mockMvc
        .perform(delete("/api/v1/topologie/liens/" + id).header("Authorization", "Bearer " + admin))
        .andExpect(status().isNotFound());
  }
}
