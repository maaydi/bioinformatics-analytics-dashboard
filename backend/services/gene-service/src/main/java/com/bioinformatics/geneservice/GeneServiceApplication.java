package com.bioinformatics.geneservice;

import com.bioinformatics.common.config.LegacyCatalogAutoConfiguration;
import com.bioinformatics.common.config.LegacyUniprotAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication(exclude = {LegacyCatalogAutoConfiguration.class, LegacyUniprotAutoConfiguration.class})
@EnableAsync
@EnableDiscoveryClient
@EntityScan(basePackages = {
        "com.bioinformatics.geneservice.catalog.entity",
        "com.bioinformatics.geneservice.savedfilter.entity"
})
@EnableJpaRepositories(basePackages = {
        "com.bioinformatics.geneservice.catalog.repository",
        "com.bioinformatics.geneservice.savedfilter.repository"
})
public class GeneServiceApplication {

    static void main(String[] args) {
        SpringApplication.run(GeneServiceApplication.class, args);
    }

}