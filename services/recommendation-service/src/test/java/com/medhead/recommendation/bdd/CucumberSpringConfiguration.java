package com.medhead.recommendation.bdd;

import com.medhead.recommendation.support.IntegrationTest;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

/**
 * Contexte Spring des scénarios : le service complet avec un Kafka réel.
 */
@CucumberContextConfiguration
@SpringBootTest
@AutoConfigureMockMvc
public class CucumberSpringConfiguration extends IntegrationTest {
}
