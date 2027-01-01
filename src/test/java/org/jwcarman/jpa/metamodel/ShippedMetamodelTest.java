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

import jakarta.persistence.metamodel.StaticMetamodel;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.jwcarman.jpa.entity.BaseEntity;
import org.jwcarman.jpa.spring.audit.AuditableEntity;

/**
 * An app that runs {@code hibernate-processor} gets {@code Book_ extends BaseEntity_} and {@code
 * _Book extends _BaseEntity}, so the jar has to ship those superclasses. They are looked up by name
 * because a missing one must fail a test, not the compilation.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ShippedMetamodelTest {

  @Test
  void ships_the_jpa_metamodel_for_base_entity() throws ClassNotFoundException {
    assertThat(metamodelledBy("org.jwcarman.jpa.entity.BaseEntity_")).isEqualTo(BaseEntity.class);
  }

  @Test
  void ships_the_jakarta_data_metamodel_for_base_entity() {
    assertThat(getClass().getResource("/org/jwcarman/jpa/entity/_BaseEntity.class")).isNotNull();
  }

  @Test
  void ships_the_jpa_metamodel_for_auditable_entity() throws ClassNotFoundException {
    assertThat(metamodelledBy("org.jwcarman.jpa.spring.audit.AuditableEntity_"))
        .isEqualTo(AuditableEntity.class);
  }

  @Test
  void ships_the_jakarta_data_metamodel_for_auditable_entity() {
    assertThat(getClass().getResource("/org/jwcarman/jpa/spring/audit/_AuditableEntity.class"))
        .isNotNull();
  }

  private static Class<?> metamodelledBy(String className) throws ClassNotFoundException {
    return Class.forName(className).getAnnotation(StaticMetamodel.class).value();
  }
}
