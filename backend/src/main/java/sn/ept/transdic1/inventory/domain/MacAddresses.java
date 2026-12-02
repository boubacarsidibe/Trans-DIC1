package sn.ept.transdic1.inventory.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** Adresses MAC : une seule écriture en base, en minuscules séparées par « : ». */
public final class MacAddresses {
  private static final Pattern ACCEPTED =
      Pattern.compile("^[0-9A-Fa-f]{2}([:-][0-9A-Fa-f]{2}){5}$|^[0-9A-Fa-f]{12}$");

  private MacAddresses() {}

  /**
   * Forme normalisée ({@code aa:bb:cc:dd:ee:ff}), {@code null} pour une valeur vide.
   *
   * @throws IllegalArgumentException si la valeur n'est pas une adresse MAC
   */
  public static String normalise(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    if (!ACCEPTED.matcher(trimmed).matches()) {
      throw new IllegalArgumentException("Adresse MAC invalide : " + trimmed);
    }
    String hex = trimmed.replaceAll("[:-]", "").toLowerCase(Locale.ROOT);
    var out = new StringBuilder(17);
    for (int i = 0; i < 12; i += 2) {
      if (i > 0) {
        out.append(':');
      }
      out.append(hex, i, i + 2);
    }
    return out.toString();
  }

  /** Les cinq premiers octets ({@code aa:bb:cc:dd:ee}) : une borne diffuse ses BSSID autour. */
  public static String prefix(String normalised) {
    return normalised == null ? null : normalised.substring(0, 14);
  }
}
