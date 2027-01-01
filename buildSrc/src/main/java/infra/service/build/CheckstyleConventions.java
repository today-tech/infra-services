/*
 * Copyright 2002-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// Modifications Copyright 2021 - 2027 the TODAY authors.

package infra.service.build;

import org.gradle.api.Project;
import org.gradle.api.plugins.JavaBasePlugin;
import org.gradle.api.plugins.quality.Checkstyle;
import org.gradle.api.plugins.quality.CheckstyleExtension;
import org.gradle.api.plugins.quality.CheckstylePlugin;

/**
 * Applies the shared Checkstyle rules to Java projects.
 *
 * @author Brian Clozel
 * @author <a href="https://github.com/TAKETODAY">海子 Yang</a>
 * @since 1.0
 */
public class CheckstyleConventions {

  /**
   * Configure Checkstyle when the Java base plugin is applied.
   *
   * @param project the current project
   */
  public void apply(Project project) {
    project.getPlugins().withType(JavaBasePlugin.class, java -> {
      project.getPlugins().apply(CheckstylePlugin.class);
      CheckstyleExtension checkstyle = project.getExtensions().getByType(CheckstyleExtension.class);
      checkstyle.setToolVersion("14.5.0");
      checkstyle.getConfigDirectory().set(project.getRootProject().file("src/checkstyle"));
      project.getTasks().withType(Checkstyle.class).configureEach(task -> task.getMaxHeapSize().set("1g"));
    });
  }

}
