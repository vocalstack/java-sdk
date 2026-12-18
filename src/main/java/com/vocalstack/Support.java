package com.vocalstack;

import com.vocalstack.model.CreateSupportTicket;
import com.vocalstack.model.ReplySupportTicket;
import com.vocalstack.model.SupportMessage;
import com.vocalstack.model.SupportThread;
import com.vocalstack.model.SupportTicket;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class Support {
    private final Transport t;

    Support(Transport t) {
        this.t = t;
    }

    public CompletableFuture<SupportTicket> createTicketAsync(CreateSupportTicket ticket) {
        return t.json(Req.post("/v1/support/tickets").body(ticket), SupportTicket.class);
    }

    public SupportTicket createTicket(CreateSupportTicket ticket) {
        return Futures.await(createTicketAsync(ticket));
    }

    public SupportTicket createTicket(String message) {
        return createTicket(CreateSupportTicket.builder().message(message).build());
    }

    public CompletableFuture<List<SupportTicket>> listTicketsAsync() {
        return Pages.all(t, c -> Req.get("/v1/support/tickets").q("cursor", c), "tickets", SupportTicket.class);
    }

    public List<SupportTicket> listTickets() {
        return Futures.await(listTicketsAsync());
    }

    public CompletableFuture<SupportThread> getTicketAsync(String id) {
        return t.json(Req.get("/v1/support/tickets/" + Req.seg(id)), SupportThread.class);
    }

    public SupportThread getTicket(String id) {
        return Futures.await(getTicketAsync(id));
    }

    public CompletableFuture<SupportMessage> replyTicketAsync(String id, String message) {
        return t.json(Req.post("/v1/support/tickets/" + Req.seg(id) + "/messages").body(new ReplySupportTicket(message)), SupportMessage.class);
    }

    public SupportMessage replyTicket(String id, String message) {
        return Futures.await(replyTicketAsync(id, message));
    }

    public CompletableFuture<SupportTicket> closeTicketAsync(String id) {
        return t.json(Req.post("/v1/support/tickets/" + Req.seg(id) + "/close"), SupportTicket.class);
    }

    public SupportTicket closeTicket(String id) {
        return Futures.await(closeTicketAsync(id));
    }
}
