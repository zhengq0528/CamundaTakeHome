package org.example;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.camunda.bpm.model.bpmn.Bpmn;
import org.camunda.bpm.model.bpmn.BpmnModelInstance;
import org.camunda.bpm.model.bpmn.instance.FlowNode;
import org.camunda.bpm.model.bpmn.instance.SequenceFlow;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Command line:
 *   java -jar YourApp.jar approveInvoice invoiceProcessed
 * Result (no line breaks):
 *   The path from approveInvoice to invoiceProcessed is:
 *   [approveInvoice, invoice_approved, prepareBankTransfer, ServiceTask_1, invoiceProcessed]
 */
public class InvoicePathFinder {

    private static final String INVOICE_BPMN_URL =
            "https://n35ro2ic4d.execute-api.eu-central-1.amazonaws.com/prod/engine-rest/process-definition/key/invoice/xml";

    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("Expected two arguments: <startNodeId> <endNodeId>");
            System.exit(-1);
        }

        String startId = args[0];
        String endId = args[1];

        try {
            String json = fetchJson(INVOICE_BPMN_URL);
            String bpmnXml = extractBpmnXml(json);

            BpmnModelInstance modelInstance = readModel(bpmnXml);

            FlowNode startNode = modelInstance.getModelElementById(startId);
            FlowNode endNode = modelInstance.getModelElementById(endId);

            if (startNode == null || endNode == null) {
                System.err.println("Start or end node not found in BPMN model.");
                System.exit(-1);
            }

            List<FlowNode> path = findPath(startNode, endNode);

            if (path == null) {
                System.err.println("No path found between " + startId + " and " + endId);
                System.exit(-1);
            }

            // Convert path to list of IDs for output
            List<String> ids = new ArrayList<>();
            for (FlowNode node : path) {
                ids.add(node.getId());
            }

            System.out.print("The path from " + startId + " to " + endId + " is: " + ids);

        } catch (Exception e) {
            // Any unexpected error -> exit code -1
            e.printStackTrace(System.err);
            System.exit(-1);
        }
    }

    /**
     * Performs a simple HTTP GET and returns the response body as String.
     */
    private static String fetchJson(String urlString) throws IOException {
        HttpURLConnection connection = null;
        InputStream in = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP GET failed with status " + status);
            }

            in = connection.getInputStream();
            return readInputStream(in);

        } finally {
            if (in != null) {
                in.close();
            }
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readInputStream(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] data = new byte[4096];
        int n;
        while ((n = in.read(data, 0, data.length)) != -1) {
            buffer.write(data, 0, n);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }


    /**
     * Uses Jackson to parse the JSON and return the "bpmn20Xml" field.
     */
    private static String extractBpmnXml(String json) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(json);
        JsonNode xmlNode = root.get("bpmn20Xml");
        if (xmlNode == null || xmlNode.isNull()) {
            throw new IOException("bpmn20Xml field not found in JSON");
        }
        return xmlNode.asText();
    }

    /**
     * Reads a BPMN model instance from an XML string via Camunda's Model API.
     */
    private static BpmnModelInstance readModel(String xml) {
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            return Bpmn.readModelFromStream(in);
        } catch (IOException e) {
            // ByteArrayInputStream.close() doesn't throw, but keep signature happy
            throw new RuntimeException("Error reading BPMN model", e);
        }
    }

    /**
     * Finds one path from start to end using DFS.
     * The path will not contain loops (no node appears twice).
     */
    private static List<FlowNode> findPath(FlowNode start, FlowNode end) {
        Set<FlowNode> visited = new HashSet<>();
        List<FlowNode> currentPath = new ArrayList<>();
        if (dfs(start, end, visited, currentPath)) {
            return currentPath;
        }
        return null;
    }

    /**
     * Depth-first search.
     *
     * @return true if a path was found and currentPath contains it.
     */
    private static boolean dfs(
            FlowNode current,
            FlowNode target,
            Set<FlowNode> visited,
            List<FlowNode> currentPath
    ) {
        visited.add(current);
        currentPath.add(current);

        if (current.equals(target)) {
            return true;
        }

        Collection<SequenceFlow> outgoing = current.getOutgoing();
        if (outgoing != null) {
            for (SequenceFlow flow : outgoing) {
                FlowNode next = flow.getTarget();
                if (!visited.contains(next)) {
                    if (dfs(next, target, visited, currentPath)) {
                        return true;
                    }
                }
            }
        }

        // Backtrack
        currentPath.remove(currentPath.size() - 1);
        return false;
    }
}
