package com.example.campaign.campaign;

public final class CampaignEvents {

    public static final String AGGREGATE_TYPE = "Campaign";
    public static final String CAMPAIGN_CREATED = "CampaignCreated";
    public static final String CAMPAIGN_FINISHED = "CampaignFinished";
    public static final String CAMPAIGN_RETRY_REQUESTED = "CampaignRetryRequested";

    private CampaignEvents() {
    }
}
