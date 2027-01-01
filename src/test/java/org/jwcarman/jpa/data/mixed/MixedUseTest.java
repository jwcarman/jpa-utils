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
package org.jwcarman.jpa.data.mixed;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** One application using Spring Data and Jakarta Data repositories on the same entity. */
@SpringBootTest(classes = MixedConfig.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MixedUseTest {

  @Autowired private NoteSpringRepository springNotes;
  @Autowired private NoteDataRepository jakartaNotes;
  @Autowired private PlatformTransactionManager transactionManager;

  private TransactionTemplate transaction;

  @BeforeEach
  void setUp() {
    transaction = new TransactionTemplate(transactionManager);
    springNotes.deleteAll();
  }

  @Test
  void the_jakarta_repository_is_the_generated_one() {
    assertThat(jakartaNotes.getClass().getSimpleName()).isEqualTo("NoteDataRepository_");
  }

  @Nested
  class In_one_transaction {

    @Test
    void spring_sees_a_jakarta_insert() {
      Boolean seen =
          transaction.execute(
              _ -> springNotes.existsById(jakartaNotes.insert(new Note("jakarta")).getId()));

      assertThat(seen).isTrue();
    }

    @Test
    void jakarta_sees_a_flushed_spring_insert() {
      Boolean seen =
          transaction.execute(
              _ ->
                  jakartaNotes
                      .findById(springNotes.saveAndFlush(new Note("spring")).getId())
                      .isPresent());

      assertThat(seen).isTrue();
    }

    @Test
    void jakarta_does_not_see_a_spring_insert_that_is_not_flushed() {
      Boolean seen =
          transaction.execute(
              _ -> jakartaNotes.findById(springNotes.save(new Note("spring")).getId()).isPresent());

      assertThat(seen).isFalse();
    }

    @Test
    void commit_keeps_writes_from_both() {
      transaction.executeWithoutResult(
          _ -> {
            springNotes.save(new Note("spring"));
            jakartaNotes.insert(new Note("jakarta"));
          });

      assertThat(springNotes.findAll())
          .extracting(Note::getText)
          .containsExactlyInAnyOrder("spring", "jakarta");
    }

    @Test
    void rollback_undoes_writes_from_both() {
      transaction.executeWithoutResult(
          status -> {
            springNotes.saveAndFlush(new Note("spring"));
            jakartaNotes.insert(new Note("jakarta"));
            status.setRollbackOnly();
          });

      assertThat(springNotes.count()).isZero();
    }
  }

  /**
   * Auditing is not supported through Jakarta Data: Spring's entity listener doesn't run there. If
   * one of these starts failing, the warning in the Jakarta Data guide is out of date.
   */
  @Nested
  class Auditing {

    @Test
    void fills_every_field_on_a_spring_save() {
      Note note = reload(springNotes.save(new Note("spring")).getId());

      assertThat(note.getCreatedDate()).isNotNull();
      assertThat(note.getModifiedDate()).isNotNull();
      assertThat(note.getCreatedBy()).isEqualTo("alice");
      assertThat(note.getModifiedBy()).isEqualTo("alice");
    }

    @Test
    void leaves_every_field_null_on_a_jakarta_insert() {
      UUID id = transaction.execute(_ -> jakartaNotes.insert(new Note("jakarta")).getId());

      Note note = reload(id);

      assertThat(note.getCreatedDate()).isNull();
      assertThat(note.getModifiedDate()).isNull();
      assertThat(note.getCreatedBy()).isNull();
      assertThat(note.getModifiedBy()).isNull();
    }

    @Test
    void leaves_the_modified_date_stale_on_a_jakarta_update() {
      UUID id = springNotes.save(new Note("first")).getId();
      Instant modified = reload(id).getModifiedDate();

      transaction.executeWithoutResult(
          _ -> {
            Note note = jakartaNotes.findById(id).orElseThrow();
            note.rewrite("second");
            jakartaNotes.update(note);
          });

      assertThat(reload(id).getText()).isEqualTo("second");
      assertThat(reload(id).getModifiedDate()).isEqualTo(modified);
    }

    private Note reload(UUID id) {
      return springNotes.findById(id).orElseThrow();
    }
  }
}
