package sn.ept.transdic1.inventory.dto;

import jakarta.validation.constraints.*;
import java.util.UUID;
import sn.ept.transdic1.inventory.domain.*;

public record EquipmentRequest(
    @NotBlank @Size(max = 64) String inventoryCode,
    @NotBlank @Size(max = 120) String name,
    @NotBlank @Size(max = 45) String managementAddress,
    @NotNull EquipmentType type,
    @NotNull EquipmentStatus status,
    @NotNull UUID siteId,
    @Size(max = 120) String zone,
    @Size(max = 17) String macAddress) {

  /** Requête sans zone ni adresse MAC (équipement ordinaire). */
  public EquipmentRequest(
      String inventoryCode,
      String name,
      String managementAddress,
      EquipmentType type,
      EquipmentStatus status,
      UUID siteId) {
    this(inventoryCode, name, managementAddress, type, status, siteId, null, null);
  }
}
