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
package org.jwcarman.jpa.data.page;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.jpa.entity.BaseEntity;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PropertyPathsTest {

  @Nested
  class Resolves {

    @Test
    void a_field() {
      assertThat(PropertyPaths.exists(Order.class, "number")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "version"})
    void an_inherited_field(String property) {
      assertThat(PropertyPaths.exists(Order.class, property)).isTrue();
    }

    @Test
    void a_property_with_only_a_getter() {
      assertThat(PropertyPaths.exists(Order.class, "displayName")).isTrue();
    }

    @Test
    void a_one_letter_property_with_only_a_getter() {
      assertThat(PropertyPaths.exists(Order.class, "x")).isTrue();
    }

    @Test
    void an_acronym_property_with_only_a_getter() {
      assertThat(PropertyPaths.exists(Order.class, "URL")).isTrue();
    }

    @Test
    void a_boolean_property_with_only_an_is_getter() {
      assertThat(PropertyPaths.exists(Order.class, "overdue")).isTrue();
    }

    @Test
    void a_path_through_an_embeddable() {
      assertThat(PropertyPaths.exists(Order.class, "shipTo.city")).isTrue();
    }

    @Test
    void a_path_through_an_association() {
      assertThat(PropertyPaths.exists(Order.class, "customer.shipTo.city")).isTrue();
    }

    @Test
    void a_path_through_a_getter() {
      assertThat(PropertyPaths.exists(Order.class, "billTo.city")).isTrue();
    }
  }

  @Nested
  class Does_not_resolve {

    @ParameterizedTest
    @ValueSource(
        strings = {
          "nope",
          "shipTo.nope",
          "nope.city",
          "",
          "shipTo.",
          ".city",
          "shipTo..city",
          "Number",
          "DisplayName",
        })
    void an_unknown_segment(String path) {
      assertThat(PropertyPaths.exists(Order.class, path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"lines.sku", "lines.first", "lines.empty", "labels.empty"})
    void a_path_through_a_collection(String path) {
      assertThat(PropertyPaths.exists(Order.class, path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"number.bytes", "quantity.value"})
    void a_path_into_a_basic_value(String path) {
      assertThat(PropertyPaths.exists(Order.class, path)).isFalse();
    }

    @Test
    void the_class_of_the_object() {
      assertThat(PropertyPaths.exists(Order.class, "class")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"discount", "nothing", "something", "land", "get", "is", "sue"})
    void a_method_that_is_not_a_getter(String path) {
      assertThat(PropertyPaths.exists(Order.class, path)).isFalse();
    }
  }

  // The fields are never read; they exist so the paths have something to resolve to.

  static class Address {
    String city;
  }

  static class Customer {
    Address shipTo;
  }

  static class Line {
    String sku;
  }

  static class Order extends BaseEntity {
    String number;
    int quantity;
    Address shipTo;
    Customer customer;
    List<Line> lines;
    Map<String, String> labels;

    String getDisplayName() {
      return number;
    }

    String getX() {
      return number;
    }

    String getURL() {
      return number;
    }

    boolean isOverdue() {
      return false;
    }

    Address getBillTo() {
      return shipTo;
    }

    int getDiscount(int percent) {
      return percent;
    }

    void getNothing() {}

    String something() {
      return number;
    }

    String island() {
      return number;
    }

    String get() {
      return number;
    }

    boolean is() {
      return true;
    }

    String issue() {
      return number;
    }
  }
}
