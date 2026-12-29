package com.cmacgm.gbs.rst.api.graph;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import com.azure.core.credential.TokenCredential;
import com.azure.identity.ClientSecretCredentialBuilder;
import com.cmacgm.gbs.rst.api.common.error.ApiException;
import com.cmacgm.gbs.rst.api.mail.application.MailProperties;
import com.cmacgm.gbs.rst.api.timesheet.config.TimesheetSharePointProperties;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphDriveItem;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphFile;
import com.cmacgm.gbs.rst.api.graph.MicrosoftGraphModels.GraphFolder;
import com.microsoft.graph.core.authentication.AzureIdentityAuthenticationProvider;
import com.microsoft.graph.models.BodyType;
import com.microsoft.graph.models.Drive;
import com.microsoft.graph.models.DriveCollectionResponse;
import com.microsoft.graph.models.DriveItem;
import com.microsoft.graph.models.DriveItemCollectionResponse;
import com.microsoft.graph.models.EmailAddress;
import com.microsoft.graph.models.FieldValueSet;
import com.microsoft.graph.models.Folder;
import com.microsoft.graph.models.ItemBody;
import com.microsoft.graph.models.ListItem;
import com.microsoft.graph.models.ListItemCollectionResponse;
import com.microsoft.graph.models.Message;
import com.microsoft.graph.models.Recipient;
import com.microsoft.graph.models.Site;
import com.microsoft.graph.models.odataerrors.ODataError;
import com.microsoft.graph.serviceclient.GraphServiceClient;
import com.microsoft.graph.sites.item.lists.item.items.ItemsRequestBuilder;
import com.microsoft.graph.users.item.sendmail.SendMailPostRequestBody;

import okhttp3.OkHttpClient;
import okhttp3.Protocol;

/**
 * Microsoft Graph access to SharePoint drives and lists via the official SDK.
 */
@Service
public class MicrosoftGraphService {

    private static final Logger log = LoggerFactory.getLogger(MicrosoftGraphService.class);
    private static final String[] SCOPES = {"https://graph.microsoft.com/.default"};
    private static final int LIST_PAGE_SIZE = 200;

    private final MicrosoftGraphProperties properties;
    private final TimesheetSharePointProperties sharePoint;
    private final MailProperties mail;
    private final Object lock = new Object();

    private volatile GraphServiceClient graph;
    private volatile String siteId;
    private volatile String driveId;

    /**
     * @param properties Graph client-credentials
     * @param sharePoint Timesheet library location
     * @param mail send-as mailbox
     */
    public MicrosoftGraphService(
            MicrosoftGraphProperties properties,
            TimesheetSharePointProperties sharePoint,
            MailProperties mail) {
        this.properties = properties;
        this.sharePoint = sharePoint;
        this.mail = mail;
    }

    /**
     * @return configured Graph properties
     */
    public MicrosoftGraphProperties properties() {
        return properties;
    }

    /**
     * Resolves a drive item by folder path under the Timesheet library.
     *
     * @param driveItemPath path relative to the library root, for example
     *        {@code 3.Production/Data Input/MyHR}
     * @return drive item
     */
    public GraphDriveItem getDriveItem(String driveItemPath) {
        String itemId = rootItemId(driveItemPath);
        log.info("Microsoft Graph getDriveItem {}", itemId);
        return toView(invoke("get drive item " + driveItemPath, () ->
                graph().drives().byDriveId(driveId()).items().byDriveItemId(itemId).get()));
    }

    /**
     * Lists immediate children of a folder path.
     *
     * @param driveItemPath folder path relative to the library root
     * @return child drive items, never null
     */
    public List<GraphDriveItem> getChildrenByFolderPath(String driveItemPath) {
        GraphDriveItem item = getDriveItem(driveItemPath);
        if (!item.isFolder()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "graph-not-folder",
                    "SharePoint path is not a folder: " + driveItemPath);
        }
        return getChildrenByFolderId(item.id());
    }

    /**
     * Lists immediate children of a folder drive item.
     *
     * @param driveItemId folder item id
     * @return child drive items, never null
     */
    public List<GraphDriveItem> getChildrenByFolderId(String driveItemId) {
        requireItemId(driveItemId);
        DriveItemCollectionResponse response = invoke("list children", () ->
                graph().drives().byDriveId(driveId()).items().byDriveItemId(driveItemId).children().get());
        List<DriveItem> value = response.getValue();
        if (value == null) {
            return List.of();
        }
        List<GraphDriveItem> items = new ArrayList<>(value.size());
        for (DriveItem item : value) {
            items.add(toView(item));
        }
        return items;
    }

    /**
     * Downloads file content by drive item id.
     *
     * @param driveItemId file item id
     * @return content stream
     */
    public InputStream getDriveItemContentById(String driveItemId) {
        requireItemId(driveItemId);
        return invoke("download content", () ->
                graph().drives().byDriveId(driveId()).items().byDriveItemId(driveItemId).content().get());
    }

    /**
     * Downloads file bytes by drive item id.
     *
     * @param driveItemId file item id
     * @return content
     */
    public byte[] getDriveItemBytesById(String driveItemId) {
        try (InputStream content = getDriveItemContentById(driveItemId)) {
            return content.readAllBytes();
        } catch (IOException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "graph-download-failed",
                    "Unable to read SharePoint file: " + ex.getMessage());
        }
    }

    /**
     * Creates or replaces a file under a folder path in the Timesheet library.
     *
     * @param folderPath folder relative to the library root, for example
     *        {@code 4.RST/2.UAT}
     * @param fileName file name
     * @param content file bytes
     * @param contentType unused; Graph simple upload is octet-stream
     * @return created or updated drive item
     */
    public GraphDriveItem putDriveItemContent(
            String folderPath, String fileName, byte[] content, MediaType contentType) {
        if (fileName == null || fileName.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "graph-file-name-required", "SharePoint file name is required.");
        }
        String itemPath = MicrosoftGraphPaths.folderPath(folderPath, fileName);
        String itemId = rootItemId(itemPath);
        log.info("Microsoft Graph putDriveItemContent {}", itemId);
        byte[] body = content == null ? new byte[0] : content;
        invoke("upload " + itemPath, () -> {
            graph().drives()
                    .byDriveId(driveId())
                    .items()
                    .byDriveItemId(itemId)
                    .content()
                    .put(new ByteArrayInputStream(body));
            return Boolean.TRUE;
        });
        return getDriveItem(itemPath);
    }

    /**
     * Sends HTML mail from the configured Timesheet mailbox.
     * Does nothing when Graph credentials are missing.
     *
     * @param subject subject
     * @param html body
     * @param to recipients
     */
    public void sendMail(String subject, String html, List<String> to) {
        if (!properties.hasCredentials()) {
            log.info("Microsoft Graph sendMail skipped: credentials missing");
            return;
        }
        if (subject == null || subject.isBlank() || html == null || html.isBlank()
                || to == null || to.isEmpty()) {
            log.warn("Microsoft Graph sendMail skipped: subject, body or recipients missing");
            return;
        }
        SendMailPostRequestBody body = new SendMailPostRequestBody();
        Message message = new Message();
        message.setSubject(subject);
        ItemBody itemBody = new ItemBody();
        itemBody.setContentType(BodyType.Html);
        itemBody.setContent(html);
        message.setBody(itemBody);
        List<Recipient> recipients = new ArrayList<>(to.size());
        for (String address : to) {
            if (address == null || address.isBlank()) {
                continue;
            }
            Recipient recipient = new Recipient();
            EmailAddress email = new EmailAddress();
            email.setAddress(address.trim());
            recipient.setEmailAddress(email);
            recipients.add(recipient);
        }
        if (recipients.isEmpty()) {
            log.warn("Microsoft Graph sendMail skipped: no valid recipients");
            return;
        }
        message.setToRecipients(recipients);
        body.setMessage(message);
        invoke("send mail", () -> {
            graph().users().byUserId(mail.from()).sendMail().post(body);
            return Boolean.TRUE;
        });
    }

    /**
     * Returns a drive item when it exists.
     *
     * @param driveItemPath path relative to the library root
     * @return item, or empty when Graph returns 404
     */
    public Optional<GraphDriveItem> findDriveItem(String driveItemPath) {
        String itemId = rootItemId(driveItemPath);
        try {
            DriveItem item = graph().drives().byDriveId(driveId()).items().byDriveItemId(itemId).get();
            return item == null ? Optional.empty() : Optional.of(toView(item));
        } catch (ApiException ex) {
            throw ex;
        } catch (ODataError ex) {
            if (statusOf(ex) == 404) {
                return Optional.empty();
            }
            throw graphFailure("get drive item " + driveItemPath, statusOf(ex), messageOf(ex));
        } catch (com.microsoft.kiota.ApiException ex) {
            if (statusOf(ex) == 404) {
                return Optional.empty();
            }
            throw graphFailure("get drive item " + driveItemPath, statusOf(ex), ex.getMessage());
        } catch (RuntimeException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "graph-unreachable",
                    "Microsoft Graph is unreachable: " + ex.getMessage());
        }
    }

    /**
     * Creates the folder and any missing parents.
     *
     * @param folderPath folder relative to the library root
     * @return folder item
     */
    public GraphDriveItem ensureFolder(String folderPath) {
        return findDriveItem(folderPath).orElseGet(() -> createFolder(folderPath));
    }

    /**
     * Downloads file bytes by folder + file name.
     *
     * @param folderPath folder relative to the library root
     * @param fileName file name
     * @return file bytes
     */
    public byte[] getFileBytes(String folderPath, String fileName) {
        String itemPath = MicrosoftGraphPaths.folderPath(folderPath, fileName);
        GraphDriveItem item = getDriveItem(itemPath);
        try (InputStream content = getDriveItemContentById(item.id())) {
            return content.readAllBytes();
        } catch (IOException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "graph-download-failed",
                    "Unable to read SharePoint file " + itemPath + ": " + ex.getMessage());
        }
    }

    /**
     * Loads drive item metadata by id.
     *
     * @param driveItemId item id
     * @return drive item
     */
    public GraphDriveItem getDriveItemById(String driveItemId) {
        requireItemId(driveItemId);
        return toView(invoke("get drive item by id", () ->
                graph().drives().byDriveId(driveId()).items().byDriveItemId(driveItemId).get()));
    }

    /**
     * Reads only the header of a list, so its availability can be checked.
     *
     * @param siteWebUrl site web URL
     * @param listNameOrId list display name or id
     */
    public void requireList(String siteWebUrl, String listNameOrId) {
        String resolvedSiteId = resolveSiteId(siteWebUrl.trim());
        invoke("get list " + listNameOrId, () ->
                graph().sites().bySiteId(resolvedSiteId).lists().byListId(listNameOrId.trim()).get());
    }

    /**
     * Reads every list item's field bag from a SharePoint list (paginated).
     * The list id argument may be the list display name or GUID.
     *
     * @param siteWebUrl site web URL, for example
     *        {@code https://cmacgmgroup.sharepoint.com/sites/CMA-GlobalBusinessServices}
     * @param listNameOrId list display name or id, for example {@code GBS Process}
     * @return field maps in list order; never null
     */
    public List<Map<String, Object>> getListItemFields(String siteWebUrl, String listNameOrId) {
        return getListItemFields(siteWebUrl, listNameOrId, null);
    }

    /**
     * Reads list item fields, optionally restricting the expanded field set.
     * Default {@code $expand=fields} omits many custom columns (for example
     * {@code RSTApplicability}); pass internal names via {@code fieldSelect}.
     *
     * @param siteWebUrl site web URL
     * @param listNameOrId list display name or id
     * @param fieldSelect SharePoint internal field names for {@code fields($select=…)}; null = all default fields
     * @return field maps in list order; never null
     */
    public List<Map<String, Object>> getListItemFields(
            String siteWebUrl, String listNameOrId, String[] fieldSelect) {
        if (siteWebUrl == null || siteWebUrl.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "graph-site-required", "SharePoint site URL is required.");
        }
        if (listNameOrId == null || listNameOrId.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "graph-list-required", "SharePoint list name is required.");
        }
        String resolvedSiteId = resolveSiteId(siteWebUrl.trim());
        String listId = listNameOrId.trim();
        String expand = fieldsExpand(fieldSelect);
        log.info("Microsoft Graph getListItemFields site={} list={} expand={}", siteWebUrl, listId, expand);

        ItemsRequestBuilder items = graph().sites()
                .bySiteId(resolvedSiteId)
                .lists()
                .byListId(listId)
                .items();
        ListItemCollectionResponse page = invoke("list items " + listId, () -> items.get(request -> {
            request.queryParameters.expand = new String[]{expand};
            request.queryParameters.top = LIST_PAGE_SIZE;
        }));

        List<Map<String, Object>> rows = new ArrayList<>();
        while (true) {
            List<ListItem> value = page.getValue();
            if (value != null) {
                for (ListItem item : value) {
                    rows.add(fieldsOf(item));
                }
            }
            String next = page.getOdataNextLink();
            if (next == null || next.isBlank()) {
                break;
            }
            String nextLink = next;
            page = invoke("list items page " + listId, () -> items.withUrl(nextLink).get());
        }
        log.info("Microsoft Graph getListItemFields returned {} rows for {}", rows.size(), listId);
        return rows;
    }

    private static String fieldsExpand(String[] fieldSelect) {
        if (fieldSelect == null || fieldSelect.length == 0) {
            return "fields";
        }
        StringBuilder select = new StringBuilder();
        for (String field : fieldSelect) {
            if (field == null || field.isBlank()) {
                continue;
            }
            if (select.length() > 0) {
                select.append(',');
            }
            select.append(field.trim());
        }
        if (select.isEmpty()) {
            return "fields";
        }
        return "fields($select=" + select + ")";
    }

    private String resolveSiteId(String siteWebUrl) {
        String graphSiteId = MicrosoftGraphPaths.siteIdFromWebUrl(siteWebUrl);
        Site site = invoke("resolve site " + siteWebUrl, () -> graph().sites().bySiteId(graphSiteId).get());
        if (site.getId() == null || site.getId().isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "graph-site-missing",
                    "SharePoint site was not found: " + siteWebUrl);
        }
        return site.getId();
    }

    private static Map<String, Object> fieldsOf(ListItem item) {
        Map<String, Object> fields = new LinkedHashMap<>();
        FieldValueSet fieldSet = item == null ? null : item.getFields();
        if (fieldSet != null && fieldSet.getAdditionalData() != null) {
            for (Map.Entry<String, Object> entry : fieldSet.getAdditionalData().entrySet()) {
                String key = entry.getKey();
                if (key == null || key.startsWith("@")) {
                    continue;
                }
                fields.put(key, entry.getValue());
            }
        }
        if (!fields.containsKey("id") && !fields.containsKey("ID") && item != null && item.getId() != null) {
            fields.put("id", item.getId());
        }
        return fields;
    }

    private GraphServiceClient graph() {
        GraphServiceClient existing = graph;
        if (existing != null) {
            return existing;
        }
        synchronized (lock) {
            if (graph == null) {
                ensureConfigured();
                TokenCredential credential = new ClientSecretCredentialBuilder()
                        .tenantId(properties.tenantId())
                        .clientId(properties.clientId())
                        .clientSecret(properties.clientSecret())
                        .build();
                graph = new GraphServiceClient(
                        new AzureIdentityAuthenticationProvider(credential, new String[0], SCOPES),
                        insecureHttpClient());
                log.info(
                        "Microsoft Graph client created: secretName={} clientId={} tlsVerification=disabled",
                        properties.secretName(),
                        properties.clientId());
            }
            return graph;
        }
    }

    /**
     * Graph content downloads follow a redirect onto SharePoint. That host's
     * certificate is not in the runtime trust store, so TLS verification is skipped.
     */
    private static OkHttpClient insecureHttpClient() {
        TrustManager[] trustAll = new TrustManager[] {
                new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {
                    }

                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    }

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }
        };
        try {
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAll, new SecureRandom());
            return new OkHttpClient.Builder()
                    .sslSocketFactory(sslContext.getSocketFactory(), (X509TrustManager) trustAll[0])
                    .hostnameVerifier((hostname, session) -> true)
                    // SharePoint accepts the upload over HTTP/1.1. A MyHR workbook takes about a minute.
                    .protocols(List.of(Protocol.HTTP_1_1))
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .readTimeout(3, TimeUnit.MINUTES)
                    .writeTimeout(3, TimeUnit.MINUTES)
                    .callTimeout(3, TimeUnit.MINUTES)
                    .build();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to build Graph HTTP client", ex);
        }
    }

    private String siteId() {
        String existing = siteId;
        if (existing != null) {
            return existing;
        }
        synchronized (lock) {
            if (siteId == null) {
                String graphSiteId = MicrosoftGraphPaths.siteIdFromWebUrl(sharePoint.site());
                Site site = invoke("resolve site", () -> graph().sites().bySiteId(graphSiteId).get());
                if (site.getId() == null || site.getId().isBlank()) {
                    throw new ApiException(
                            HttpStatus.BAD_GATEWAY,
                            "graph-site-missing",
                            "SharePoint site was not found: " + sharePoint.site());
                }
                siteId = site.getId();
            }
            return siteId;
        }
    }

    private String driveId() {
        String existing = driveId;
        if (existing != null) {
            return existing;
        }
        synchronized (lock) {
            if (driveId == null) {
                driveId = resolveTimesheetDriveId();
            }
            return driveId;
        }
    }

    private String resolveTimesheetDriveId() {
        DriveCollectionResponse response = invoke("list drives", () ->
                graph().sites().bySiteId(siteId()).drives().get());
        List<Drive> drives = response.getValue();
        if (drives != null) {
            for (Drive drive : drives) {
                if (sharePoint.library().equals(drive.getName()) && drive.getId() != null) {
                    return drive.getId();
                }
            }
        }
        throw new ApiException(
                HttpStatus.BAD_GATEWAY,
                "graph-drive-missing",
                "SharePoint library was not found: " + sharePoint.library());
    }

    private void ensureConfigured() {
        if (!properties.hasCredentials()) {
            throw new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "graph-not-configured",
                    "Microsoft Graph credentials are missing. Set AZURE_TENANT_ID, "
                            + "MS_GRAPH_CLIENT_ID and MS_GRAPH_CLIENT_SECRET "
                            + "(secret name " + properties.secretName() + ").");
        }
    }

    private <T> T invoke(String action, GraphCall<T> call) {
        try {
            T result = call.run();
            if (result == null) {
                throw new ApiException(
                        HttpStatus.BAD_GATEWAY,
                        "graph-empty-response",
                        "Microsoft Graph returned an empty response for " + action);
            }
            return result;
        } catch (ApiException ex) {
            throw ex;
        } catch (ODataError ex) {
            throw graphFailure(action, statusOf(ex), messageOf(ex));
        } catch (com.microsoft.kiota.ApiException ex) {
            throw graphFailure(action, statusOf(ex), ex.getMessage());
        } catch (RuntimeException ex) {
            throw new ApiException(
                    HttpStatus.BAD_GATEWAY,
                    "graph-unreachable",
                    "Microsoft Graph is unreachable: " + ex.getMessage());
        }
    }

    private static ApiException graphFailure(String action, int status, String detail) {
        String suffix = detail == null || detail.isBlank() ? "" : ": " + truncate(detail);
        return new ApiException(
                HttpStatus.BAD_GATEWAY,
                "graph-request-failed",
                "Graph request failed for " + action + " (HTTP " + status + ")" + suffix);
    }

    private static int statusOf(com.microsoft.kiota.ApiException ex) {
        int status = ex.getResponseStatusCode();
        return status > 0 ? status : 502;
    }

    private static String messageOf(ODataError error) {
        if (error.getError() != null && error.getError().getMessage() != null) {
            return error.getError().getMessage();
        }
        return error.getMessage();
    }

    private static String truncate(String body) {
        String trimmed = body.trim().replace('\n', ' ');
        return trimmed.length() <= 240 ? trimmed : trimmed.substring(0, 240) + "…";
    }

    private GraphDriveItem createFolder(String folderPath) {
        String path = folderPath == null ? "" : folderPath.strip();
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "graph-path-required", "SharePoint folder path is required.");
        }
        int slash = path.lastIndexOf('/');
        String parentPath = slash < 0 ? "" : path.substring(0, slash);
        String name = slash < 0 ? path : path.substring(slash + 1);
        String parentId = parentPath.isBlank() ? "root" : ensureFolder(parentPath).id();
        DriveItem folder = new DriveItem();
        folder.setName(name);
        folder.setFolder(new Folder());
        log.info("Microsoft Graph createFolder {}", path);
        return toView(invoke("create folder " + path, () ->
                graph().drives().byDriveId(driveId()).items().byDriveItemId(parentId).children().post(folder)));
    }

    private static String rootItemId(String relativePath) {
        String path = relativePath == null ? "" : relativePath.strip();
        if (path.startsWith("/")) {
            path = path.substring(1);
        }
        if (path.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST, "graph-path-required", "SharePoint drive item path is required.");
        }
        return "root:/" + path + ":";
    }

    private static GraphDriveItem toView(DriveItem item) {
        OffsetDateTime modified = item.getLastModifiedDateTime();
        Integer childCount = item.getFolder() == null ? null : item.getFolder().getChildCount();
        return new GraphDriveItem(
                item.getId(),
                item.getName(),
                item.getWebUrl(),
                item.getSize(),
                item.getFolder() == null ? null : new GraphFolder(childCount),
                item.getFile() == null ? null : new GraphFile(item.getFile().getMimeType()),
                modified,
                item.getETag(),
                null);
    }

    private static void requireItemId(String driveItemId) {
        if (driveItemId == null || driveItemId.isBlank()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "graph-item-id-required",
                    "SharePoint drive item id is required.");
        }
    }

    @FunctionalInterface
    private interface GraphCall<T> {
        T run();
    }
}
