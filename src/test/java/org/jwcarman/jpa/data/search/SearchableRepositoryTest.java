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
package org.jwcarman.jpa.data.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import jakarta.data.Order;
import jakarta.data.Sort;
import jakarta.data.page.Page;
import jakarta.data.page.PageRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.jwcarman.jpa.entity.BaseEntity;
import org.jwcarman.jpa.spring.search.CapturingStatementInspector;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
    classes = DataSearchConfig.class,
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties =
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=org.jwcarman.jpa.spring.search.CapturingStatementInspector")
@Transactional
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchableRepositoryTest {

  private static final PageRequest EVERYTHING = PageRequest.ofSize(100);
  private static final Order<Gadget> BY_NAME = Order.by(Sort.asc("name"));

  @Autowired private GadgetRepository gadgets;

  @BeforeEach
  void setUp() {
    gadgets.insertAll(
        List.of(
            new Gadget("Anvil", "Acme", "AN1", 90),
            new Gadget("Bolt", "Acme", "BO1", 2),
            new Gadget("Clamp", "Zenith", "CL1", 15),
            new Gadget("Drill", "Zenith", "DR1", 30),
            new Gadget("Drill Bit", "Acme", "DR12", 1),
            new Gadget("File", "Racme", "FI1", 20),
            new Gadget("Glue 50% Stronger", "Stick", "GL1", 8),
            new Gadget("Glue 500 Grams", "Stick", "GL2", 9),
            new Gadget("Hook a_b", "Stick", "HO1", 4),
            new Gadget("Hook axb", "Stick", "HO2", 5),
            new Gadget("jigsaw", "Zenith", "JI1", 40),
            new Gadget("Knife", "Zenith", "KN1", 12)));
  }

  private List<String> namesFor(String term) {
    return namesOf(gadgets.search(term, EVERYTHING, BY_NAME));
  }

  private static List<String> namesOf(Page<Gadget> page) {
    return page.stream().map(Gadget::getName).toList();
  }

  @Test
  void the_generated_repository_is_injected() {
    assertThat(gadgets.getClass().getSimpleName()).isEqualTo("GadgetRepository_");
  }

  @Nested
  class Matching {

    @Test
    void contains_matches_anywhere() {
      assertThat(namesFor("rill")).containsExactly("Drill", "Drill Bit");
    }

    @Test
    void ignores_case() {
      assertThat(namesFor("DRILL")).containsExactly("Drill", "Drill Bit");
    }

    @Test
    void prefix_matches_the_start_only() {
      assertThat(namesFor("acm")).containsExactly("Anvil", "Bolt", "Drill Bit");
    }

    @Test
    void exact_matches_the_whole_value_only() {
      assertThat(namesFor("dr1")).containsExactly("Drill");
    }

    @Test
    void every_word_must_match_some_field() {
      assertThat(namesFor("drill acme")).containsExactly("Drill Bit");
      assertThat(namesFor("drill stick")).isEmpty();
    }

    @Test
    void a_percent_sign_is_literal() {
      assertThat(namesFor("50%")).containsExactly("Glue 50% Stronger");
    }

    @Test
    void an_underscore_is_literal() {
      assertThat(namesFor("a_b")).containsExactly("Hook a_b");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void a_blank_term_matches_everything(String term) {
      Page<Gadget> page = gadgets.search(term, PageRequest.ofSize(5));

      assertThat(page.content()).hasSize(5);
      assertThat(page.totalElements()).isEqualTo(12);
    }
  }

  @Nested
  class Paging {

    @Test
    void returns_the_requested_page_with_totals() {
      Page<Gadget> page = gadgets.search("", PageRequest.ofPage(2).size(5), BY_NAME);

      assertThat(namesOf(page))
          .containsExactly("File", "Glue 50% Stronger", "Glue 500 Grams", "Hook a_b", "Hook axb");
      assertThat(page.totalElements()).isEqualTo(12);
      assertThat(page.totalPages()).isEqualTo(3);
      assertThat(page.hasNext()).isTrue();
      assertThat(page.hasPrevious()).isTrue();
    }

    @Test
    void counts_only_the_matches() {
      assertThat(gadgets.search("drill", PageRequest.ofSize(1)).totalElements()).isEqualTo(2);
    }

    @Test
    void a_full_last_page_has_no_next() {
      Page<Gadget> page = gadgets.search("", PageRequest.ofPage(3).size(4), BY_NAME);

      assertThat(page.content()).hasSize(4);
      assertThat(page.hasNext()).isFalse();
    }

    @Test
    void a_page_past_the_end_is_empty() {
      Page<Gadget> page = gadgets.search("", PageRequest.ofPage(99).size(5), BY_NAME);

      assertThat(page.content()).isEmpty();
      assertThat(page.totalElements()).isEqualTo(12);
      assertThat(page.hasNext()).isFalse();
    }

    @Test
    void rejects_a_page_too_far_for_the_database_offset() {
      PageRequest request = PageRequest.ofPage(Integer.MAX_VALUE).size(100);

      assertThatIllegalArgumentException()
          .isThrownBy(() -> gadgets.search("", request, BY_NAME))
          .withMessageContaining("page " + Integer.MAX_VALUE);
    }

    @Test
    void rejects_a_page_whose_offset_overflows_a_long() {
      PageRequest request = PageRequest.ofPage(Long.MAX_VALUE).size(100);

      assertThatIllegalArgumentException()
          .isThrownBy(() -> gadgets.search("", request, BY_NAME))
          .withMessageContaining("page " + Long.MAX_VALUE);
    }

    @Test
    void rejects_cursor_requests() {
      PageRequest request = PageRequest.afterCursor(PageRequest.Cursor.forKey("x"), 1, 5, true);

      assertThatIllegalArgumentException()
          .isThrownBy(() -> gadgets.search("", request, BY_NAME))
          .withMessageContaining("cursor");
    }
  }

  @Nested
  class Without_totals {

    @Test
    void skips_the_count_query() {
      CapturingStatementInspector.clear();

      Page<Gadget> page = gadgets.search("", PageRequest.ofSize(5).withoutTotal(), BY_NAME);

      assertThat(page.hasTotals()).isFalse();
      assertThat(CapturingStatementInspector.statements())
          .singleElement()
          .asString()
          .doesNotContain("count(");
    }

    @Test
    void knows_there_is_a_next_page() {
      Page<Gadget> page = gadgets.search("", PageRequest.ofSize(5).withoutTotal(), BY_NAME);

      assertThat(namesOf(page)).containsExactly("Anvil", "Bolt", "Clamp", "Drill", "Drill Bit");
      assertThat(page.hasNext()).isTrue();
    }

    @Test
    void knows_a_full_last_page_is_the_last() {
      Page<Gadget> page = gadgets.search("", PageRequest.ofPage(3).size(4).withoutTotal(), BY_NAME);

      assertThat(page.content()).hasSize(4);
      assertThat(page.hasNext()).isFalse();
    }

    @Test
    void accepts_the_largest_page_size() {
      Page<Gadget> page =
          gadgets.search("", PageRequest.ofSize(Integer.MAX_VALUE).withoutTotal(), BY_NAME);

      assertThat(page.content()).hasSize(12);
      assertThat(page.hasNext()).isFalse();
    }
  }

  @Nested
  class Ordering {

    @Test
    void descends_when_asked() {
      assertThat(namesOf(gadgets.search("drill", EVERYTHING, Order.by(Sort.desc("name")))))
          .containsExactly("Drill Bit", "Drill");
    }

    @Test
    void applies_every_sort_in_turn() {
      Order<Gadget> order = Order.by(Sort.desc("brand"), Sort.asc("name"));

      assertThat(namesOf(gadgets.search("", PageRequest.ofSize(5), order)))
          .containsExactly("Clamp", "Drill", "Knife", "jigsaw", "Glue 50% Stronger");
    }

    @Test
    void can_ignore_case() {
      Order<Gadget> order = Order.by(Sort.descIgnoreCase("name"));

      assertThat(namesOf(gadgets.search("", PageRequest.ofSize(2), order)))
          .containsExactly("Knife", "jigsaw");
    }

    @Test
    void follows_a_dotted_path() {
      Order<Gadget> order = Order.by(Sort.asc("size.width"));

      assertThat(namesOf(gadgets.search("", PageRequest.ofSize(3), order)))
          .containsExactly("Drill Bit", "Bolt", "Hook a_b");
    }

    @Test
    void sorts_numbers_as_numbers_even_when_ignoring_case() {
      Order<Gadget> order = Order.by(Sort.ascIgnoreCase("size.width"));

      assertThat(namesOf(gadgets.search("", PageRequest.ofSize(3), order)))
          .containsExactly("Drill Bit", "Bolt", "Hook a_b");
    }

    @Test
    void defaults_to_the_identifier() {
      assertThat(gadgets.search("", EVERYTHING).content())
          .hasSize(12)
          .extracting(BaseEntity::getId)
          .isSorted();
    }

    @Test
    void an_empty_order_falls_back_to_the_identifier() {
      CapturingStatementInspector.clear();

      gadgets.search("", EVERYTHING, Order.by(List.of()));

      assertThat(CapturingStatementInspector.statements())
          .first()
          .asString()
          .containsPattern("order by \\w+\\.id");
    }

    @Test
    void keeps_rows_without_the_association_it_sorts_by() {
      insertSprocketsFromTwoMakersAndNone();
      Order<Gadget> order = Order.by(Sort.asc("maker.name"), Sort.asc("name"));

      Page<Gadget> page = gadgets.search("sprocket", EVERYTHING, order);

      assertThat(namesOf(page))
          .containsExactlyInAnyOrder("Sprocket A", "Sprocket B", "Sprocket C")
          .containsSubsequence("Sprocket B", "Sprocket A");
      assertThat(page.totalElements()).isEqualTo(3);
    }

    @Test
    void joins_an_association_once_for_several_sorts() {
      insertSprocketsFromTwoMakersAndNone();
      CapturingStatementInspector.clear();

      gadgets.search(
          "sprocket", EVERYTHING, Order.by(Sort.asc("maker.country"), Sort.asc("maker.name")));

      assertThat(CapturingStatementInspector.statements())
          .first()
          .asString()
          .containsOnlyOnce(" join ");
    }

    private void insertSprocketsFromTwoMakersAndNone() {
      Maker zed = new Maker("Zed", "US");
      Maker abe = new Maker("Abe", "US");
      gadgets.session().insertMultiple(List.of(zed, abe));
      gadgets.insertAll(
          List.of(
              new Gadget("Sprocket A", "Acme", "S1", 1).madeBy(zed),
              new Gadget("Sprocket B", "Acme", "S2", 1).madeBy(abe),
              new Gadget("Sprocket C", "Acme", "S3", 1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"nope", "size.nope", "nope.width", "name.nope", "tags", "tags.nope"})
    void rejects_an_unknown_property(String property) {
      Order<Gadget> order = Order.by(Sort.asc(property));

      assertThatIllegalArgumentException()
          .isThrownBy(() -> gadgets.search("", EVERYTHING, order))
          .withMessageContaining("\"" + property + "\"")
          .withMessageContaining(Gadget.class.getName());
    }
  }
}
