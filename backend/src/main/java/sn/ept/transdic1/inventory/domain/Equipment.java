package sn.ept.transdic1.inventory.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Équipement inventorié. {@code @DynamicUpdate} : un changement de statut (collecte, sonde ICMP)
 * n'écrit que la colonne changée et n'écrase pas une modification d'inventaire faite entre-temps.
 */
@Entity
@DynamicUpdate
public class Equipment {
  @Id private UUID id;

  @Column(name = "inventory_code", nullable = false, unique = true)
  private String inventoryCode;

  @Column(nullable = false)
  private String name;

  @Column(name = "management_address", nullable = false, unique = true)
  private String managementAddress;

  @Enumerated(EnumType.STRING)
  @Column(name = "equipment_type", nullable = false)
  private EquipmentType type;

  @Enumerated(EnumType.STRING)
  @Column(name = "operational_status", nullable = false)
  private EquipmentStatus status;

  @Column(name = "is_fictitious", nullable = false)
  private boolean fictitious;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "site_id")
  private Site site;

  @Column(length = 120)
  private String manufacturer;

  @Column(length = 120)
  private String model;

  @Column(name = "operating_system", length = 120)
  private String operatingSystem;

  /** Zone dans le site (« Bâtiment A, amphi 2 ») : regroupe les capteurs Wi-Fi (ADR 0062). */
  @Column(length = 120)
  private String zone;

  /** Adresse MAC de l'équipement (aa:bb:cc:dd:ee:ff), unique ; sert à reconnaître une borne. */
  @Column(name = "mac_address", length = 17, unique = true)
  private String macAddress;

  @Column(name = "monitoring_enabled", nullable = false)
  private boolean monitoringEnabled = true;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected Equipment() {}

  public Equipment(
      String code,
      String name,
      String address,
      EquipmentType type,
      EquipmentStatus status,
      Site site) {
    id = UUID.randomUUID();
    inventoryCode = code;
    this.name = name;
    managementAddress = address;
    this.type = type;
    this.status = status;
    this.site = site;
    createdAt = Instant.now();
    updatedAt = createdAt;
  }

  @PreUpdate
  void touch() {
    updatedAt = Instant.now();
  }

  public void update(
      String name, String address, EquipmentType type, EquipmentStatus status, Site site) {
    this.name = name;
    managementAddress = address;
    this.type = type;
    this.status = status;
    this.site = site;
  }

  /**
   * La collecte ne répond plus : l'équipement passe hors service, sauf s'il est déjà en maintenance
   * ou déjà hors service. Retourne vrai si le statut a changé.
   */
  public boolean markUnreachable() {
    if (status == EquipmentStatus.MAINTENANCE || status == EquipmentStatus.DOWN) {
      return false;
    }
    status = EquipmentStatus.DOWN;
    return true;
  }

  /**
   * Une mesure vient d'arriver : un équipement donné hors service ou de statut inconnu repasse en
   * service. Un statut dégradé ou de maintenance, décidé ailleurs, n'est pas touché.
   */
  public boolean markReachable() {
    if (status != EquipmentStatus.DOWN && status != EquipmentStatus.UNKNOWN) {
      return false;
    }
    status = EquipmentStatus.UP;
    return true;
  }

  public UUID getId() {
    return id;
  }

  public String getInventoryCode() {
    return inventoryCode;
  }

  public String getName() {
    return name;
  }

  public String getManagementAddress() {
    return managementAddress;
  }

  public EquipmentType getType() {
    return type;
  }

  public EquipmentStatus getStatus() {
    return status;
  }

  public Site getSite() {
    return site;
  }

  public String getManufacturer() {
    return manufacturer;
  }

  public void setManufacturer(String manufacturer) {
    this.manufacturer = manufacturer;
  }

  public String getModel() {
    return model;
  }

  public void setModel(String model) {
    this.model = model;
  }

  public String getOperatingSystem() {
    return operatingSystem;
  }

  public void setOperatingSystem(String operatingSystem) {
    this.operatingSystem = operatingSystem;
  }

  public String getZone() {
    return zone;
  }

  public void setZone(String zone) {
    this.zone = zone == null || zone.isBlank() ? null : zone.trim();
  }

  public String getMacAddress() {
    return macAddress;
  }

  /** Adresse déjà normalisée par {@link MacAddresses#normalise(String)}. */
  public void setMacAddress(String macAddress) {
    this.macAddress = macAddress;
  }

  public boolean isMonitoringEnabled() {
    return monitoringEnabled;
  }

  public void setMonitoringEnabled(boolean monitoringEnabled) {
    this.monitoringEnabled = monitoringEnabled;
  }

  public boolean isFictitious() {
    return fictitious;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
