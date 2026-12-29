package mousemaster;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mousemaster.mode.Mode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReflectionMetadataTest {

    /**
     * A mode mutation rebuilds the records of a mode by reflection, and the native image allows
     * only the constructors and the methods that the metadata names. A record of a mode that the
     * metadata gives a constructor needs its canonical constructor and its accessors there: a new
     * component makes the registered constructor stale.
     */
    @Test
    void eachRegisteredRecordOfAModeHasItsCanonicalConstructorAndAccessors() throws IOException {
        JsonObject metadata = JsonParser.parseString(Files.readString(Path.of(
                "src/main/resources/META-INF/native-image/reachability-metadata.json")))
                                        .getAsJsonObject();
        Map<String, List<JsonObject>> methodsByTypeName = new HashMap<>();
        for (JsonElement element : metadata.getAsJsonArray("reflection")) {
            JsonObject entry = element.getAsJsonObject();
            if (entry.get("type").isJsonPrimitive() && entry.has("methods"))
                methodsByTypeName.computeIfAbsent(entry.get("type").getAsString(),
                        typeName -> new ArrayList<>()).addAll(entry.getAsJsonArray("methods")
                                                                   .asList().stream()
                                                                   .map(JsonElement::getAsJsonObject)
                                                                   .toList());
        }
        List<String> missingMethods = new ArrayList<>();
        for (Class<?> record : modeRecords()) {
            Set<String> methodNames = new HashSet<>();
            Set<List<String>> constructorParameterTypes = new HashSet<>();
            for (JsonObject method : methodsByTypeName.getOrDefault(record.getName(), List.of())) {
                String name = method.get("name").getAsString();
                methodNames.add(name);
                if (name.equals("<init>"))
                    constructorParameterTypes.add(method.getAsJsonArray("parameterTypes")
                                                        .asList().stream()
                                                        .map(JsonElement::getAsString)
                                                        .toList());
            }
            if (constructorParameterTypes.isEmpty())
                continue;
            RecordComponent[] components = record.getRecordComponents();
            List<String> canonicalParameterTypes = Arrays.stream(components)
                    .map(component -> component.getType().getName()).toList();
            if (!constructorParameterTypes.contains(canonicalParameterTypes))
                missingMethods.add(record.getName() + ".<init>" + canonicalParameterTypes);
            for (RecordComponent component : components)
                if (!methodNames.contains(component.getName()))
                    missingMethods.add(record.getName() + "." + component.getName() + "()");
        }
        assertEquals(List.of(), missingMethods);
    }

    /** The records that the components of a mode hold, and those that their components hold. */
    private static Set<Class<?>> modeRecords() {
        Set<Class<?>> records = new LinkedHashSet<>();
        Deque<Type> types = new ArrayDeque<>(List.of(Mode.class));
        while (!types.isEmpty()) {
            Type type = types.pop();
            if (type instanceof ParameterizedType parameterizedType) {
                types.addAll(List.of(parameterizedType.getActualTypeArguments()));
                types.add(parameterizedType.getRawType());
            }
            else if (type instanceof Class<?> recordType && recordType.isRecord() &&
                     records.add(recordType))
                for (RecordComponent component : recordType.getRecordComponents())
                    types.add(component.getGenericType());
        }
        return records;
    }

}
