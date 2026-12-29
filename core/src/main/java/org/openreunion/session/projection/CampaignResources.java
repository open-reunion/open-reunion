package org.openreunion.session.projection;

/** Public home Treasury, ore stocks, and manufacturing rate exposed by {@link CampaignView.Active}. */
public record CampaignResources(
        long credits,
        long detoxin,
        long energon,
        long kremir,
        long lepitium,
        long raenium,
        long texon,
        int productionRate) {}
