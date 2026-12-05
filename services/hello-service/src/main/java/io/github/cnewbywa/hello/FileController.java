package io.github.cnewbywa.hello;

import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Header;
import io.micronaut.http.annotation.QueryValue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reads a file for the caller. */
@Controller("/files")
public class FileController {

  private static final Logger LOG = LoggerFactory.getLogger(FileController.class);

  @Get
  public String read(@QueryValue String name, @Header("Authorization") String authorization)
      throws IOException {
    LOG.info("reading {} for {}", name, authorization);
    return Files.readString(Path.of("/data/" + name));
  }
}
