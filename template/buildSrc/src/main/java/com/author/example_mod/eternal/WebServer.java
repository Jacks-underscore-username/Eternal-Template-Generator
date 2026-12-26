package com.author.example_mod.eternal;

import static spark.Spark.*;

import com.author.example_mod.eternal.storageFormats.Jsonb;
import com.author.example_mod.eternal.storageFormats.Jsonb.*;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class WebServer {
  private static final int port = 8000;

  public static void main(String[] args) {
    Path filePath = Paths.get("reflectionData." + N2Wrapper.getExtension());
    if (!filePath.toFile().exists())
      filePath = Paths.get("buildSrc", "src", "main", "resources", "reflectionData." + N2Wrapper.getExtension());
    if (!filePath.toFile().exists())
      filePath = Paths.get("src", "main", "resources", "reflectionData." + N2Wrapper.getExtension());

    port(port);
    staticFiles.location("/website");

    enableCORS();

    N2Wrapper data = new N2Wrapper(filePath);
    post("/data", (req, res) -> {
      res.type("application/json");

      JObject request = (JObject) Jsonb.parse(req.body());
      String command = request.get("command", JString.class).value;
      List<String> rawPath = request.get("path", JArray.class).values.stream().map(part -> ((JString) part).value).toList();
      List<Value> path = rawPath.stream().map(Jsonb::parse).toList();
      System.out.println(command.toUpperCase() + " " + path.stream().map(Value::toPlainString).reduce((prev, part) -> prev + "." + part).orElse(""));

      Value result = switch (command) {
        case "get" -> data.get(path);
        case "keys" -> data.getKeys(path);
        case "type" -> new JString(data.getType(path).name());
        case "exists" -> new JBoolean(data.exists(path));
        default -> throw new RuntimeException("Uh oh");
      };

      Map<Value, Value> response = new HashMap<>();
      response.put(new JString("command"), new JString(command));
      response.put(new JString("result"), result);
      return new JObject(response).toString();
    });

    System.out.println("Server running on http://localhost:" + port);

  }

  private static void enableCORS() {
    before((request, response) -> {
      response.header("Access-Control-Allow-Origin", "*");
      response.header("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
      response.header("Access-Control-Allow-Headers", "Content-Type, Authorization, Accept");
    });

    options("/*", (request, response) -> {
      response.status(200);
      return "OK";
    });
  }
}
