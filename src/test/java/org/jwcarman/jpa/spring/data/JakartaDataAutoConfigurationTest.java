/*
 * Copyright © 2025 James Carman
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jwcarman.jpa.spring.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.HibernateException;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.orm.jpa.hibernate.SharedSessionCreator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JakartaDataAutoConfigurationTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withPropertyValues("spring.datasource.generate-unique-name=true")
          .withConfiguration(
              AutoConfigurations.of(
                  JakartaDataAutoConfiguration.class,
                  DataSourceAutoConfiguration.class,
                  HibernateJpaAutoConfiguration.class));

  @Test
  void provides_a_stateless_session() {
    runner.run(context -> assertThat(context).hasSingleBean(StatelessSession.class));
  }

  @Test
  void the_session_works_inside_a_transaction() {
    runner.run(
        context -> {
          StatelessSession session = context.getBean(StatelessSession.class);
          TransactionTemplate transaction =
              new TransactionTemplate(context.getBean(PlatformTransactionManager.class));

          Integer one = transaction.execute(_ -> selectOne(session));

          assertThat(one).isEqualTo(1);
        });
  }

  @Test
  void the_session_fails_outside_a_transaction() {
    runner.run(
        context -> {
          StatelessSession session = context.getBean(StatelessSession.class);

          assertThatExceptionOfType(HibernateException.class)
              .isThrownBy(() -> selectOne(session))
              .withMessageContaining("transaction-synchronized");
        });
  }

  @Test
  void backs_off_when_the_application_defines_its_own() {
    runner
        .withUserConfiguration(CustomSessionConfig.class)
        .run(
            context ->
                assertThat(context)
                    .hasSingleBean(StatelessSession.class)
                    .getBean(StatelessSession.class)
                    .isSameAs(CustomSessionConfig.CUSTOM));
  }

  @Test
  void backs_off_without_jakarta_data() {
    runner
        .withClassLoader(new FilteredClassLoader("jakarta.data"))
        .run(
            context ->
                assertThat(context)
                    .hasNotFailed()
                    .hasSingleBean(EntityManagerFactory.class)
                    .doesNotHaveBean(StatelessSession.class));
  }

  @Test
  void backs_off_without_springs_shared_session_creator() {
    runner
        .withClassLoader(new FilteredClassLoader(SharedSessionCreator.class))
        .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(StatelessSession.class));
  }

  @Test
  void backs_off_without_an_entity_manager_factory() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(JakartaDataAutoConfiguration.class))
        .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(StatelessSession.class));
  }

  @Test
  void is_listed_for_spring_boot_to_discover() {
    assertThat(ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()))
        .contains(JakartaDataAutoConfiguration.class.getName());
  }

  private static Integer selectOne(StatelessSession session) {
    return session.createSelectionQuery("select 1", Integer.class).getSingleResult();
  }

  @Configuration(proxyBeanMethods = false)
  static class CustomSessionConfig {
    static final StatelessSession CUSTOM = mock(StatelessSession.class);

    @Bean
    StatelessSession customStatelessSession() {
      return CUSTOM;
    }
  }
}
