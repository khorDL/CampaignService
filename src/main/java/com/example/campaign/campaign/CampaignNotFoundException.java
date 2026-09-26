package com.example.campaign.campaign;

import java.util.UUID;

public class CampaignNotFoundException extends RuntimeException {

    public CampaignNotFoundException(UUID id) {
        super("Campaign " + id + " not found");
    }
}
