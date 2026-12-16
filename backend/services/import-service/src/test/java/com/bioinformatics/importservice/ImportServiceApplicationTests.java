package com.bioinformatics.importservice;

import com.bioinformatics.gene.model.v1.SavedFilterClient;
import com.bioinformatics.importservice.uniprot.ImportJobExecutor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ImportServiceApplicationTests {
    @MockitoBean
    ImportJobExecutor importJobExecutor;

    @Autowired
    ApplicationContext context;

    @Test
    void contextRegisterSavedFilterClient() {
        assertThat(context.getBeansOfType(SavedFilterClient.class)).hasSize(1);
    }

}
