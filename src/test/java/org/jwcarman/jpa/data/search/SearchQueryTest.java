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

import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.data.Order;
import jakarta.data.exceptions.DataException;
import jakarta.data.page.PageRequest;
import jakarta.persistence.PersistenceException;
import java.util.List;
import org.hibernate.StatelessSession;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SearchQueryTest {

  @Test
  void wraps_a_persistence_failure_like_the_generated_methods_do() {
    PersistenceException failure = new PersistenceException("boom");
    StatelessSession session = mock(StatelessSession.class);
    when(session.getCriteriaBuilder()).thenThrow(failure);
    PageRequest request = PageRequest.ofSize(1);
    SearchQuery<Gadget> query = new SearchQuery<>(session, Gadget.class, "x", Order.by(List.of()));

    assertThatExceptionOfType(DataException.class)
        .isThrownBy(() -> query.page(request))
        .withMessage("boom")
        .withCause(failure);
  }
}
