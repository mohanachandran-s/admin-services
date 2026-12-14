package io.mosip.mergedtest.pms;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * PMS-INTO-ADMIN batch 16 (DESIGN ADR-PMS-4, swagger; AC-1/AC-2): with PMS embedded, admin's API documentation
 * {@code /v1/admin/v3/api-docs} documents exactly what it documented at the base commit (golden
 * {@code golden/admin-api-docs-2b8d1ad.json}, captured from the running base stack): same paths and operations,
 * same schemas, no PMS path (PMS controllers or the PMS login child context's mappings). The PMS partner and
 * policy groups document the PMS paths of standalone PMS.
 */
@RunWith(SpringRunner.class)
@SpringBootTest(classes = FullApplicationContextWithPmsTest.FullApplication.class, properties = {
		"mosip.admin.module.pms.enabled=true" })
@ContextConfiguration(initializers = FullApplicationContextWithPmsTest.PmsTestConfigInitializer.class)
public class AdminApiDocsParityTest {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	@Autowired
	private ConfigurableApplicationContext context;

	private MockMvc mockMvc;

	@Before
	public void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup((WebApplicationContext) context).build();
	}

	@Test
	public void adminApiDocsEqualTheBaseApiDocs() throws Exception {
		JsonNode actual = apiDocs("/v1/admin/v3/api-docs");
		dump("admin-api-docs-actual.json", actual);
		assertEqualsBaseApiDocs(actual);
	}

	/**
	 * Asserts that admin's ungrouped api-docs equal the base golden: same operations (with their ids), paths,
	 * schemas and tags. Servers come from the environment's config and are not compared. The springdoc
	 * 3.0.1 to 3.1.1 alignment (DESIGN version_alignment) changed three schema keywords for admin with or without
	 * PMS ({@code AdminApiDocsWithoutPmsParityTest}): {@code deprecated} on properties, {@code format: time-local}
	 * and {@code minLength: 1}; they are left out of both sides.
	 *
	 * @param actual the api-docs served at {@code /v1/admin/v3/api-docs}
	 * @throws IOException if the golden cannot be read
	 */
	public static void assertEqualsBaseApiDocs(JsonNode actual) throws IOException {
		JsonNode golden = withoutVersionDeltas(resource("golden/admin-api-docs-2b8d1ad.json"));
		JsonNode docs = withoutVersionDeltas(actual.deepCopy());
		assertEquals(operations(golden), operations(docs));
		assertEquals("paths", golden.get("paths"), docs.get("paths"));
		assertEquals("components", golden.get("components"), docs.get("components"));
		assertEquals("tags", golden.get("tags"), docs.get("tags"));
	}

	private static JsonNode withoutVersionDeltas(JsonNode node) {
		if (node instanceof ObjectNode object) {
			object.remove("deprecated");
			if ("time-local".equals(object.path("format").asText())) {
				object.remove("format");
			}
			if (object.path("minLength").asInt(-1) == 1) {
				object.remove("minLength");
			}
		}
		node.forEach(AdminApiDocsParityTest::withoutVersionDeltas);
		return node;
	}

	@Test
	public void adminApiDocsDocumentNoPmsPath() throws Exception {
		Set<String> paths = paths(apiDocs("/v1/admin/v3/api-docs"));
		assertTrue(paths.toString(), paths.stream().noneMatch(p -> p.startsWith("/v1/partnermanager")
				|| p.startsWith("/v1/policymanager")));
	}

	@Test
	public void partnerGroupDocumentsThePartnerPathsOfStandalonePms() throws Exception {
		JsonNode actual = apiDocs("/v1/admin/v3/api-docs/partner");
		dump("partner-api-docs-actual.json", actual);
		Set<String> paths = paths(actual);
		assertTrue(paths.toString(), paths.stream().allMatch(p -> p.startsWith("/v1/partnermanager/")));
		assertEquals(paths(resource("golden/pms-partner-api-docs-2b8d1ad.json")), paths);
	}

	@Test
	public void policyGroupDocumentsThePolicyPathsOfStandalonePms() throws Exception {
		JsonNode actual = apiDocs("/v1/admin/v3/api-docs/policy");
		dump("policy-api-docs-actual.json", actual);
		assertEquals(paths(resource("golden/pms-policy-api-docs-2b8d1ad.json")), paths(actual));
		assertEquals("Policy Manager Services API documentation", actual.at("/info/title").asText());
	}

	private JsonNode apiDocs(String url) throws Exception {
		String body = mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		return MAPPER.readTree(body);
	}

	private static Set<String> paths(JsonNode docs) {
		Set<String> paths = new TreeSet<>();
		docs.get("paths").fieldNames().forEachRemaining(paths::add);
		return paths;
	}

	private static Set<String> operations(JsonNode docs) {
		Set<String> operations = new TreeSet<>();
		docs.get("paths").fields().forEachRemaining(path -> path.getValue().fields().forEachRemaining(
				op -> operations.add(op.getKey() + " " + path.getKey() + " " + op.getValue().path("operationId").asText())));
		return operations;
	}

	static JsonNode resource(String name) throws IOException {
		try (InputStream in = new ClassPathResource(name).getInputStream()) {
			return MAPPER.readTree(in);
		}
	}

	/** Writes the actual documentation under target/ for a reviewer comparing it with the golden. */
	static void dump(String name, JsonNode docs) throws IOException {
		Path target = Paths.get("target", "api-docs-parity");
		Files.createDirectories(target);
		MAPPER.writerWithDefaultPrettyPrinter().writeValue(target.resolve(name).toFile(), docs);
	}
}
