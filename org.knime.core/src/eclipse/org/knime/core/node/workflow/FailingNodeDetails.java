package org.knime.core.node.workflow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.knime.core.node.util.CheckUtils;
import org.knime.core.node.workflow.NodeID.NodeIDSuffix;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Structured, immutable representation of a try-catch failure: the failing node plus the (possibly nested) tree of
 * inner failures that led to it. Carried through {@link FlowTryCatchContext} so the Catch node can serialize it as
 * either flush-left text ({@link #toText()}) or a JSON document ({@link #toJson()}), without having to reproduce
 * the tree-walking logic itself.
 *
 * @noreference This class is not intended to be referenced by clients.
 * @author Bernd Wiswedel, KNIME GmbH, Konstanz, Germany
 * @since 5.12
 */
public final class FailingNodeDetails {

    /** Value of the {@code type} field for native nodes. */
    public static final String TYPE_NATIVE_NODE = "nativenode";

    /** Value of the {@code type} field for components (subnodes). */
    public static final String TYPE_COMPONENT = "component";

    /** Value of the {@code type} field for metanodes. */
    public static final String TYPE_METANODE = "metanode";

    private final String m_id;
    private final String m_type;
    private final String m_name;
    private final String m_message;
    private final String m_details;
    private final List<FailingNodeDetails> m_children;

    /**
     * @param id workflow-root-relative node id (e.g. {@code "5:0:12"}); may be empty when no node context is available
     * @param type one of {@link #TYPE_NATIVE_NODE}, {@link #TYPE_COMPONENT}, {@link #TYPE_METANODE}
     * @param name node name (display name)
     * @param message short failure message
     * @param details longer issue text, or {@code null}
     * @param children nested failing entries; may be {@code null} or empty
     */
    public FailingNodeDetails(final String id, final String type, final String name, final String message,
        final String details, final List<FailingNodeDetails> children) {
        m_id = CheckUtils.checkArgumentNotNull(id);
        m_type = CheckUtils.checkArgumentNotNull(type);
        m_name = CheckUtils.checkArgumentNotNull(name);
        m_message = CheckUtils.checkArgumentNotNull(message);
        m_details = details;
        m_children = children == null ? List.of() : List.copyOf(children);
    }

    /** Convenience factory for an entry without children. */
    public static FailingNodeDetails leaf(final String id, final String type, final String name, final String message,
        final String details) {
        return new FailingNodeDetails(id, type, name, message, details, List.of());
    }

    /** @return the workflow-root-relative node id (e.g. {@code "5:0:12"}); empty when no context was available */
    public String getId() {
        return m_id;
    }

    /** @return one of {@link #TYPE_NATIVE_NODE}, {@link #TYPE_COMPONENT}, {@link #TYPE_METANODE} */
    public String getType() {
        return m_type;
    }

    /** @return the node's display name */
    public String getName() {
        return m_name;
    }

    /** @return the short failure message */
    public String getMessage() {
        return m_message;
    }

    /** @return the longer issue text, or {@code null}; never set for components/metanodes */
    public String getDetails() {
        return m_details;
    }

    /** @return nested failing entries, never {@code null} */
    public List<FailingNodeDetails> getChildren() {
        return m_children;
    }

    /**
     * Flush-left text representation: one line per entry, top-most included. Format: {@code <id> <name>: <message>},
     * or {@code <name>: <message>} when {@code id} is empty. The colon-separated id path makes the nesting visible
     * without per-level indentation.
     *
     * @return the textual representation
     */
    public String toText() {
        final var sb = new StringBuilder();
        appendTextLines(sb);
        return sb.toString().stripTrailing();
    }

    private void appendTextLines(final StringBuilder sb) {
        if (m_id.isEmpty()) {
            sb.append(m_name).append(": ").append(m_message).append('\n');
        } else {
            sb.append('#').append(m_id).append(' ').append(m_name).append(": ").append(m_message).append('\n');
        }
        for (var c : m_children) {
            c.appendTextLines(sb);
        }
    }

    /**
     * Pretty-printed JSON serialization of this entry. The fields {@code id}, {@code type}, {@code name},
     * {@code message}, {@code details} are always present; {@code details} is {@code null} when not set. The
     * {@code children} key is only emitted for non-native entries; for native nodes it is omitted entirely.
     *
     * @return a pretty-printed JSON document
     */
    public String toJson() {
        final var mapper = new ObjectMapper();
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(toJsonNode(mapper));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize FailingNodeDetails to JSON", ex);
        }
    }

    private ObjectNode toJsonNode(final ObjectMapper mapper) {
        final var node = mapper.createObjectNode();
        node.put("id", m_id);
        node.put("type", m_type);
        node.put("name", m_name);
        node.put("message", m_message);
        if (StringUtils.isNotEmpty(m_details)) {
            node.put("details", m_details);
        } else {
        	node.putNull("details");
        }
        if (!TYPE_NATIVE_NODE.equals(m_type)) {
            final ArrayNode arr = node.putArray("children");
            m_children.forEach(c -> arr.add(c.toJsonNode(mapper)));
        }
        return node;
    }

    /**
     * Recursively builds {@link FailingNodeDetails} entries from a {@link NodeMessage} child-error map. Used to fill
     * the {@code children} list of a component-level entry. A node is only recursed into when it is a
     * {@link SubNodeContainer} with non-empty child errors; otherwise it is added as a leaf. The {@code id} on each
     * entry is workflow-root-relative — the project-root prefix is stripped via
     * {@link NodeIDSuffix#create(NodeID, NodeID)}. {@code details} is only populated for native-node entries that
     * actually have a {@link NodeMessage#getIssue() message issue}; for component/metanode entries it is always
     * {@code null}.
     *
     * @param wfm the workflow manager owning the nodes in {@code childErrors}
     * @param childErrors map from node id to error message; may be {@code null} or empty
     * @return an immutable list of child entries (possibly empty)
     */
    public static List<FailingNodeDetails> childrenFrom(final WorkflowManager wfm,
        final Map<NodeID, NodeMessage> childErrors) {
        if (childErrors == null || childErrors.isEmpty()) {
            return List.of();
        }
        final NodeID rootId = wfm.getProjectWFM().getID();
        final var result = new ArrayList<FailingNodeDetails>(childErrors.size());
        for (var entry : childErrors.entrySet()) {
            final NodeID id = entry.getKey();
            final NodeMessage msg = entry.getValue();
            final NodeContainer nc = wfm.getNodeContainer(id);
            final String name = nc != null ? nc.getName() : id.toString();
            final String type = typeOf(nc);
            final List<FailingNodeDetails> children;
            if (!msg.getChildErrors().isEmpty() && nc instanceof SubNodeContainer childSnc) {
                children = childrenFrom(childSnc.getWorkflowManager(), msg.getChildErrors());
            } else {
                children = List.of();
            }
            final String details = TYPE_NATIVE_NODE.equals(type) ? msg.getIssue().orElse(null) : null;
            result.add(new FailingNodeDetails(stripRoot(rootId, id), type, name, msg.getMessage(), details, children));
        }
        return List.copyOf(result);
    }

    /**
     * Computes the {@code id} string relative to {@code rootId}; falls back to {@code nodeId.toString()} when
     * {@code nodeId} is not a descendant of {@code rootId}. Used by callers that need to build the entry's
     * workflow-root-relative id outside of {@link #childrenFrom(WorkflowManager, Map)}.
     *
     * @param rootId the prefix to strip (typically the project root WFM's id), may be {@code null}
     * @param nodeId the node id to strip; must not be {@code null}
     * @return the stripped id string (possibly empty if {@code nodeId} equals {@code rootId})
     */
    public static String stripRoot(final NodeID rootId, final NodeID nodeId) {
        if (nodeId.equals(rootId)) {
            return "";
        }
        if (rootId == null || !nodeId.hasPrefix(rootId)) {
            return nodeId.toString();
        }
        return NodeIDSuffix.create(rootId, nodeId).toString();
    }

    /**
     * Maps a {@link NodeContainer} to one of the {@code TYPE_*} constants.
     *
     * @param nc the container, may be {@code null}
     * @return one of {@link #TYPE_NATIVE_NODE}, {@link #TYPE_COMPONENT}, {@link #TYPE_METANODE}
     * @throws IllegalStateException if {@code nc} is {@code null} or of an unknown type
     *
     */
    public static String typeOf(final NodeContainer nc) {
        if (nc instanceof NativeNodeContainer) {
            return TYPE_NATIVE_NODE;
        }
        if (nc instanceof SubNodeContainer) {
            return TYPE_COMPONENT;
        }
        if (nc instanceof WorkflowManager) {
            return TYPE_METANODE;
        }
        throw new IllegalStateException("Unable to determine type of node container: " + nc);
    }
}
