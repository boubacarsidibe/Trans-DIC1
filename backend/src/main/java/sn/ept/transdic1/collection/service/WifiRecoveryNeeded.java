package sn.ept.transdic1.collection.service;

import java.util.List;
import java.util.UUID;

/**
 * Publié après un bilan de reprise où des bornes sont restées muettes (ADR 0062) : leur relance par
 * le contrôleur peut être demandée.
 */
public record WifiRecoveryNeeded(UUID reviewId, List<UUID> silentAccessPoints) {}
