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
package org.jwcarman.jpa.metamodel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.jwcarman.jpa.spring.search.Person;
import org.jwcarman.jpa.spring.search.PersonRepository;
import org.jwcarman.jpa.spring.search.SpringBootConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.ContextConfiguration;

/**
 * The jar ships metamodel classes that refer to {@code jakarta.data} types, and {@code
 * jakarta.data-api} is optional. This runs a Spring Data app without it, in surefire's {@code
 * no-jakarta-data} execution, which takes it off the classpath.
 */
@Tag("no-jakarta-data")
@DataJpaTest(showSql = false)
@ContextConfiguration(classes = SpringBootConfig.class)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NoJakartaDataTest {

  @Autowired private PersonRepository repository;

  @Test
  void jakarta_data_is_not_on_the_classpath() {
    assertThatExceptionOfType(ClassNotFoundException.class)
        .isThrownBy(() -> Class.forName("jakarta.data.metamodel.SortableAttribute"));
  }

  @Test
  void spring_data_search_still_works() {
    repository.saveAndFlush(new Person("Ada", "Lovelace"));

    assertThat(repository.search("love", Pageable.ofSize(5)))
        .extracting(Person::getFirstName)
        .containsExactly("Ada");
  }

  @Test
  void spring_data_auditing_still_works() {
    Person saved = repository.saveAndFlush(new Person("Ada", "Lovelace"));

    assertThat(saved.getCreatedBy()).isEqualTo("test");
  }
}
