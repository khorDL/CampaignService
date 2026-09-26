package com.example.campaign;

import org.springframework.boot.SpringApplication;

public class TestCampaignApplication {

	public static void main(String[] args) {
		SpringApplication.from(CampaignApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
