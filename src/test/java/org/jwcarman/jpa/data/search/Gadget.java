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

import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import java.util.HashSet;
import java.util.Set;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jwcarman.jpa.entity.BaseEntity;
import org.jwcarman.jpa.search.MatchMode;
import org.jwcarman.jpa.search.Searchable;

@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Gadget extends BaseEntity {

  @Searchable private String name;

  @Searchable(match = MatchMode.PREFIX)
  private String brand;

  @Searchable(match = MatchMode.EXACT)
  private String code;

  @Embedded private Dimensions size;

  @ManyToOne private Maker maker;

  @ElementCollection private Set<String> tags = new HashSet<>();

  public Gadget(String name, String brand, String code, int width) {
    this.name = name;
    this.brand = brand;
    this.code = code;
    this.size = new Dimensions(width);
  }

  public Gadget madeBy(Maker maker) {
    this.maker = maker;
    return this;
  }
}
