package sn.ept.transdic1.collection.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import sn.ept.transdic1.collection.dto.WifiControllerDtos.ReviewResponse;
import sn.ept.transdic1.collection.service.WifiRecoveryReviewService;

@Tag(
    name = "Wi-Fi",
    description =
        "Qualité du Wi-Fi mesurée par les capteurs posés dans les salles (ADR 0062). Consultation"
            + " pour tous les rôles, limitée aux sites attribués.")
@RestController
@RequestMapping("/api/v1/wifi")
public class WifiReviewController {
  private final WifiRecoveryReviewService reviews;

  public WifiReviewController(WifiRecoveryReviewService reviews) {
    this.reviews = reviews;
  }

  @Operation(
      summary = "Bilans de reprise du Wi-Fi après les retours de courant",
      description =
          "Les 50 derniers bilans : bornes revenues, muettes ou inconnues, durée de reprise.")
  @GetMapping("/bilans")
  public List<ReviewResponse> reviews(@RequestParam(required = false) UUID siteId) {
    return reviews.reviews(siteId);
  }
}
