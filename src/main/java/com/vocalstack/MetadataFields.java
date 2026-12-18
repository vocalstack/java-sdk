package com.vocalstack;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.vocalstack.model.CreateMetadataField;
import com.vocalstack.model.MetadataField;
import com.vocalstack.model.MetadataFieldTypeInfo;
import com.vocalstack.model.MetadataIcon;
import com.vocalstack.model.MetadataValue;
import com.vocalstack.model.UpdateMetadataField;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class MetadataFields {
    private final Transport t;

    MetadataFields(Transport t) {
        this.t = t;
    }

    public CompletableFuture<List<MetadataField>> listAsync() {
        return Futures.map(t.json(Req.get("/v1/metadata-fields")), n -> Pages.many(n, "fields", MetadataField.class));
    }

    public List<MetadataField> list() {
        return Futures.await(listAsync());
    }

    public CompletableFuture<MetadataField> createAsync(CreateMetadataField field) {
        return t.json(Req.post("/v1/metadata-fields").body(field), MetadataField.class);
    }

    public MetadataField create(CreateMetadataField field) {
        return Futures.await(createAsync(field));
    }

    public CompletableFuture<MetadataField> updateAsync(String id, UpdateMetadataField fields, String... resetToDefault) {
        ObjectNode body = Json.tree(fields);
        for (String k : resetToDefault) {
            body.putNull(k);
        }
        return t.json(Req.patch("/v1/metadata-fields/" + Req.seg(id)).body(body), MetadataField.class);
    }

    public MetadataField update(String id, UpdateMetadataField fields, String... resetToDefault) {
        return Futures.await(updateAsync(id, fields, resetToDefault));
    }

    public CompletableFuture<Void> deleteAsync(String id) {
        return t.none(Req.delete("/v1/metadata-fields/" + Req.seg(id)));
    }

    public void delete(String id) {
        Futures.await(deleteAsync(id));
    }

    public CompletableFuture<List<MetadataValue>> valuesAsync(String id, @Nullable String q, @Nullable Integer limit) {
        Req r = Req.get("/v1/metadata-fields/" + Req.seg(id) + "/values").q("q", q).q("limit", limit);
        return Futures.map(t.json(r), n -> Pages.many(n, "values", MetadataValue.class));
    }

    public List<MetadataValue> values(String id, @Nullable String q, @Nullable Integer limit) {
        return Futures.await(valuesAsync(id, q, limit));
    }

    public List<MetadataValue> values(String id) {
        return values(id, null, null);
    }

    public CompletableFuture<List<MetadataIcon>> iconsAsync() {
        return Futures.map(t.json(Req.get("/v1/metadata-icons")), n -> Pages.many(n, "icons", MetadataIcon.class));
    }

    public List<MetadataIcon> icons() {
        return Futures.await(iconsAsync());
    }

    public CompletableFuture<List<MetadataFieldTypeInfo>> typesAsync() {
        return Futures.map(t.json(Req.get("/v1/metadata-field-types")), n -> Pages.many(n, "types", MetadataFieldTypeInfo.class));
    }

    public List<MetadataFieldTypeInfo> types() {
        return Futures.await(typesAsync());
    }
}
