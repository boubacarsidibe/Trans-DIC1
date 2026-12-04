package sn.ept.transdic1.collection.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import sn.ept.transdic1.collection.service.SnmpClient.Reading;

/**
 * Lecture du cache CDP (CISCO-CDP-MIB), en repli de LLDP (ADR 0034, mise à jour du 2026-12-02).
 * Calcul pur, comme {@link LldpTable}.
 *
 * <p>Du matériel Cisco ancien, ou laissé dans sa configuration d'usine, parle CDP et pas LLDP. Le
 * cache CDP dit la même chose que la table LLDP — qui est au bout de chaque port — sous une autre
 * forme : l'index est le numéro d'interface locale ({@code ifIndex}) suivi d'un numéro d'ordre, le
 * voisin s'identifie par son nom ({@code cdpCacheDeviceId}) et non par une adresse matérielle, et
 * son adresse est rendue en octets bruts dans la valeur, non dans l'index.
 *
 * <p>Il n'est lu que si LLDP ne rend rien : sur un équipement qui parle les deux, le même voisin
 * viendrait deux fois.
 */
public final class CdpTable {
  /** Protocole enregistré avec les voisins lus ici. */
  public static final String PROTOCOL = "CDP";

  /** Racine de {@code cdpCacheEntry}. */
  static final String CACHE_ENTRY = "1.3.6.1.4.1.9.9.23.1.2.1.1";

  public static final String CACHE_ADDRESS_TYPE = CACHE_ENTRY + ".3";
  public static final String CACHE_ADDRESS = CACHE_ENTRY + ".4";
  public static final String CACHE_DEVICE_ID = CACHE_ENTRY + ".6";
  public static final String CACHE_DEVICE_PORT = CACHE_ENTRY + ".7";
  public static final String CACHE_PLATFORM = CACHE_ENTRY + ".8";

  /** Nom court des interfaces (IF-MIB {@code ifName}), pour dire « sur Gi0/1 ». */
  public static final String IF_NAME = "1.3.6.1.2.1.31.1.1.1.1";

  /** Type d'adresse « ip » de CISCO-CDP-MIB ({@code CiscoNetworkProtocol}). */
  private static final int ADDRESS_IP = 1;

  private CdpTable() {}

  /**
   * Rassemble les colonnes parcourues en voisins.
   *
   * @param deviceIds colonne {@code cdpCacheDeviceId}, qui donne les lignes existantes
   * @param localPortNames noms des interfaces locales, par {@code ifIndex}
   */
  public static List<LldpTable.Neighbour> parse(
      List<Reading> addressTypes,
      List<Reading> addresses,
      List<Reading> deviceIds,
      List<Reading> devicePorts,
      List<Reading> platforms,
      Map<Integer, String> localPortNames) {
    Map<String, Integer> types = numbers(CACHE_ADDRESS_TYPE, addressTypes);
    Map<String, String> addressByRow = texts(CACHE_ADDRESS, addresses);
    Map<String, String> ports = texts(CACHE_DEVICE_PORT, devicePorts);
    Map<String, String> platformByRow = texts(CACHE_PLATFORM, platforms);

    var neighbours = new ArrayList<LldpTable.Neighbour>();
    for (var entry : texts(CACHE_DEVICE_ID, deviceIds).entrySet()) {
      String row = entry.getKey();
      String device = LldpTable.clean(entry.getValue(), 120);
      Integer interfaceIndex = interfaceIndex(row);
      if (device == null || interfaceIndex == null) {
        continue; // sans nom d'appareil ni interface locale, la ligne ne vaut rien
      }
      // Sans type annoncé, l'adresse est tenue pour IP si elle fait quatre octets ; tout autre
      // type (DECnet, Novell...) est écarté, mais le voisin reste.
      Integer type = types.get(row);
      String address = type == null || type == ADDRESS_IP ? address(addressByRow.get(row)) : null;
      neighbours.add(
          new LldpTable.Neighbour(
              interfaceIndex,
              localPortNames.get(interfaceIndex),
              device,
              LldpTable.clean(ports.get(row), 120),
              null,
              LldpTable.clean(entry.getValue(), LldpTable.MAX_TEXT),
              LldpTable.clean(platformByRow.get(row), LldpTable.MAX_DESCRIPTION),
              address,
              PROTOCOL));
    }
    return List.copyOf(neighbours);
  }

  /**
   * Adresse IPv4 rendue par {@code cdpCacheAddress}, quatre octets bruts. SNMP4J les écrit en
   * hexadécimal ({@code 0a:5e:01:01}), sauf quand les quatre sont des caractères imprimables : il
   * rend alors le texte lui-même ({@code ABCD} pour 65.66.67.68). Les deux se lisent.
   */
  static String address(String value) {
    if (value == null) {
      return null;
    }
    byte[] bytes = new byte[4];
    String hex = value.trim();
    if (hex.matches("\\p{XDigit}{2}(:\\p{XDigit}{2}){3}")) {
      String[] parts = hex.split(":");
      for (int i = 0; i < 4; i++) {
        bytes[i] = (byte) Integer.parseInt(parts[i], 16);
      }
    } else if (value.length() == 4 && value.chars().allMatch(c -> c <= 0xFF)) {
      // Pas de trim ici : un octet 32 s'écrit comme une espace.
      for (int i = 0; i < 4; i++) {
        bytes[i] = (byte) value.charAt(i);
      }
    } else {
      return null;
    }
    return LldpTable.addressOf(bytes);
  }

  /** Noms des interfaces locales, par {@code ifIndex}. */
  public static Map<Integer, String> interfaceNames(List<Reading> readings) {
    var names = new HashMap<Integer, String>();
    for (Reading reading : readings) {
      String suffix = LldpTable.suffix(IF_NAME, reading.oid());
      String value = LldpTable.clean(reading.text(), 120);
      if (suffix != null && value != null && LldpTable.parseInt(suffix) > 0) {
        names.put(LldpTable.parseInt(suffix), value);
      }
    }
    return Map.copyOf(names);
  }

  /** Numéro d'interface locale : premier nombre de l'index. */
  private static Integer interfaceIndex(String row) {
    String[] parts = row.split("\\.");
    if (parts.length < 2) {
      return null;
    }
    int index = LldpTable.parseInt(parts[0]);
    return index > 0 ? index : null;
  }

  private static Map<String, String> texts(String column, List<Reading> readings) {
    var byRow = new HashMap<String, String>();
    for (Reading reading : readings) {
      String suffix = LldpTable.suffix(column, reading.oid());
      if (suffix != null && reading.text() != null) {
        byRow.put(suffix, reading.text());
      }
    }
    return byRow;
  }

  private static Map<String, Integer> numbers(String column, List<Reading> readings) {
    var byRow = new HashMap<String, Integer>();
    for (Reading reading : readings) {
      String suffix = LldpTable.suffix(column, reading.oid());
      if (suffix == null) {
        continue;
      }
      if (reading.number() != null) {
        byRow.put(suffix, reading.number().intValue());
      } else if (reading.text() != null) {
        byRow.put(suffix, LldpTable.parseInt(reading.text()));
      }
    }
    return byRow;
  }
}
