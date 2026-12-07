package io.github.cnewbywa.bff.proxy;

import io.micronaut.context.annotation.EachProperty;
import io.micronaut.context.annotation.Parameter;
import org.jspecify.annotations.Nullable;

/** One service behind {@code /api/<name>}: where it is and which audience its tokens need. */
@EachProperty("bff.services")
public class Target {

  private final String name;
  private @Nullable String url;
  private @Nullable String audience;

  Target(@Parameter String name) {
    this.name = name;
  }

  public String getName() {
    return name;
  }

  public @Nullable String getUrl() {
    return url;
  }

  public void setUrl(String url) {
    this.url = url;
  }

  public @Nullable String getAudience() {
    return audience;
  }

  public void setAudience(String audience) {
    this.audience = audience;
  }
}
