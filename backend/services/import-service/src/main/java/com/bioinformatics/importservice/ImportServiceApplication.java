package com.bioinformatics.importservice;

import com.bioinformatics.gene.model.v1.SavedFilterClient;
import com.bioinformatics.importservice.config.ApplicationProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(clients = SavedFilterClient.class)
@EnableConfigurationProperties(ApplicationProperties.class)
@EnableCaching
@EnableScheduling
@EnableJpaRepositories(basePackageClasses = ImportServiceApplication.class)
@EntityScan(basePackageClasses = ImportServiceApplication.class)
public class ImportServiceApplication {

    static void main(String[] args) {
        SpringApplication.run(ImportServiceApplication.class, args);
    }

}
