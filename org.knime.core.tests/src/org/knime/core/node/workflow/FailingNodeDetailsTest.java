package org.knime.core.node.workflow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Unit tests for {@link FailingNodeDetails}: text and JSON serialization plus the project-root id stripping helper.
 *
 * @author Bernd Wiswedel, KNIME GmbH, Konstanz, Germany
 */
class FailingNodeDetailsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void leafTextEmitsIdNameMessage() {
        final var leaf = FailingNodeDetails.leaf("4:71:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "File not found", "/data/out.csv missing");
        assertEquals("#4:71:0:12 CSV Writer: File not found", leaf.toText());
    }

    @Test
    void leafTextUsesMessageNotDetails() {
        final var leaf = FailingNodeDetails.leaf("4:71:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "File not found", "/data/out.csv missing");
        // text uses the short `message` field even when `details` is set; details only appears in JSON
        assertEquals("#4:71:0:12 CSV Writer: File not found", leaf.toText());
    }

    @Test
    void leafTextSkipsEmptyIdPrefix() {
        final var leaf = FailingNodeDetails.leaf("", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "File not found", null);
        assertEquals("CSV Writer: File not found", leaf.toText());
    }

    @Test
    void treeTextIncludesRootAndChildrenFlushLeft() {
        final var child = FailingNodeDetails.leaf("5:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "Access denied", null);
        final var root = new FailingNodeDetails("5", FailingNodeDetails.TYPE_COMPONENT, "Outer Component",
            "Contains 1 failing node", null, List.of(child));
        final var expected = """
            #5 Outer Component: Contains 1 failing node
            #5:0:12 CSV Writer: Access denied""";
        assertEquals(expected, root.toText());
    }

    @Test
    void treeTextNestedComponentsAreFlushLeft() {
        final var leaf = FailingNodeDetails.leaf("5:0:69:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "Access denied to /data/out.csv", null);
        final var inner = new FailingNodeDetails("5:0:69", FailingNodeDetails.TYPE_COMPONENT, "Inner Component",
            "Contains 1 failing node", null, List.of(leaf));
        final var root = new FailingNodeDetails("5", FailingNodeDetails.TYPE_COMPONENT, "Outer Component",
            "Contains 1 failing node", null, List.of(inner));
        final var expected = """
            #5 Outer Component: Contains 1 failing node
            #5:0:69 Inner Component: Contains 1 failing node
            #5:0:69:0:12 CSV Writer: Access denied to /data/out.csv""";
        assertEquals(expected, root.toText());
    }

    @Test
    void jsonAlwaysIncludesDetailsForNativeNodeOmitsChildren() throws Exception {
        final var leaf = FailingNodeDetails.leaf("4:71:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "File not found", null);
        final JsonNode node = MAPPER.readTree(leaf.toJson());
        assertEquals("4:71:0:12", node.get("id").asText());
        assertEquals("nativenode", node.get("type").asText());
        assertEquals("CSV Writer", node.get("name").asText());
        assertEquals("File not found", node.get("message").asText());
        assertTrue(node.has("details"), "details field must always be present");
        assertTrue(node.get("details").isNull(), "details must be null when not set");
        assertFalse(node.has("children"), "children must be omitted for native nodes");
        assertFalse(node.has("resolutions"), "resolutions field must not exist");
    }

    @Test
    void jsonNativeNodeIncludesDetailsWhenPresent() throws Exception {
        final var leaf = FailingNodeDetails.leaf("4:71:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Reader",
            "File not found", "The file \"c:\\foo.csv\" is not present on disc");
        final JsonNode node = MAPPER.readTree(leaf.toJson());
        assertEquals("The file \"c:\\foo.csv\" is not present on disc", node.get("details").asText());
        assertFalse(node.has("children"));
    }

    @Test
    void jsonComponentHasNullDetailsAndChildrenKey() throws Exception {
        final var leaf = FailingNodeDetails.leaf("5:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "Access denied", null);
        final var root = new FailingNodeDetails("5", FailingNodeDetails.TYPE_COMPONENT, "Outer Component",
            "Contains 1 failing node", /*details*/ null, List.of(leaf));
        final JsonNode node = MAPPER.readTree(root.toJson());
        assertTrue(node.has("details"));
        assertTrue(node.get("details").isNull(), "components must have details = null");
        assertTrue(node.has("children"), "components must keep the children key");
        assertEquals(1, node.get("children").size());
        assertEquals("5:0:12", node.get("children").get(0).get("id").asText());
    }

    @Test
    void jsonComponentChildrenIsEmptyArrayWhenNoChildren() throws Exception {
        final var root = new FailingNodeDetails("5", FailingNodeDetails.TYPE_COMPONENT, "Outer Component",
            "Failed", null, List.of());
        final JsonNode node = MAPPER.readTree(root.toJson());
        assertTrue(node.has("children"));
        assertTrue(node.get("children").isArray());
        assertEquals(0, node.get("children").size());
    }

    @Test
    void jsonNestsChildrenRecursively() throws Exception {
        final var grandchild = FailingNodeDetails.leaf("313:0:69:0:12", FailingNodeDetails.TYPE_NATIVE_NODE,
            "Column Filter", "No such column", null);
        final var middle = new FailingNodeDetails("313:0:69", FailingNodeDetails.TYPE_COMPONENT, "Component Bar",
            "Contains 1 failing node", null, List.of(grandchild));
        final var root = new FailingNodeDetails("313", FailingNodeDetails.TYPE_COMPONENT, "Component Foo",
            "Contains 1 failing node", null, List.of(middle));
        final JsonNode node = MAPPER.readTree(root.toJson());
        assertEquals("313", node.get("id").asText());
        assertEquals("component", node.get("type").asText());
        assertEquals(1, node.get("children").size());
        final JsonNode child = node.get("children").get(0);
        assertEquals("313:0:69", child.get("id").asText());
        assertEquals("component", child.get("type").asText());
        assertEquals(1, child.get("children").size());
        final JsonNode grand = child.get("children").get(0);
        assertEquals("313:0:69:0:12", grand.get("id").asText());
        assertEquals("nativenode", grand.get("type").asText());
        assertFalse(grand.has("children"), "leaf native-node entries must not carry a children key");
    }

    @Test
    void jsonIsPrettyPrinted() {
        final var leaf = FailingNodeDetails.leaf("4:71:0:12", FailingNodeDetails.TYPE_NATIVE_NODE, "CSV Writer",
            "File not found", null);
        final var json = leaf.toJson();
        assertTrue(json.contains("\n"), () -> "expected pretty-printed JSON with newlines, got: " + json);
    }

    @Test
    void stripRootStripsProjectRootPrefix() {
        // root id is `3`; node id is `3:5:2`; expected stripped id is `5:2`
        final var rootId = NodeID.fromString("3");
        final var nodeId = NodeID.fromString("3:5:2");
        assertEquals("5:2", FailingNodeDetails.stripRoot(rootId, nodeId));
    }

    @Test
    void stripRootReturnsEmptyWhenIdEqualsRoot() {
        final var rootId = NodeID.fromString("3");
        assertEquals("", FailingNodeDetails.stripRoot(rootId, rootId));
    }

    @Test
    void stripRootFallsBackToFullIdWhenNotPrefixed() {
        // arbitrary unrelated ids → return raw form
        final var rootId = NodeID.fromString("9");
        final var nodeId = NodeID.fromString("3:5:2");
        assertEquals("3:5:2", FailingNodeDetails.stripRoot(rootId, nodeId));
    }

    @Test
    void typeOfReturnsExpectedConstants() {
        assertThrows(IllegalStateException.class, () -> FailingNodeDetails.typeOf(null),
            "null should throw IllegalStateException");
    }
}
