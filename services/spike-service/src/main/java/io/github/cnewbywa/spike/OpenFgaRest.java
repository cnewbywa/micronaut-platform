package io.github.cnewbywa.spike;

import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.client.annotation.Client;
import java.util.Map;

/** OpenFGA over its HTTP API, serialized by Micronaut Serde instead of the SDK's Jackson. */
@Client("${spike.openfga.url:`http://127.0.0.1:8090`}")
interface OpenFgaRest {

  @Post("/stores")
  Map<String, Object> createStore(@Body Map<String, Object> body);

  @Post("/stores/{storeId}/authorization-models")
  Map<String, Object> writeModel(String storeId, @Body Map<String, Object> body);

  @Post("/stores/{storeId}/write")
  Map<String, Object> write(String storeId, @Body Map<String, Object> body);

  @Post("/stores/{storeId}/check")
  Map<String, Object> check(String storeId, @Body Map<String, Object> body);
}
