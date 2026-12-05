package io.github.thandra.botruntime.adapter;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.thandra.botruntime.adapter.web.ConversationController;
import io.github.thandra.botruntime.application.ConversationService;
import io.github.thandra.botruntime.application.SessionNotFoundException;
import io.github.thandra.botruntime.domain.port.VersionConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ConversationController.class)
class ConversationControllerTest {
    @Autowired
    MockMvc mvc;

    @MockitoBean
    ConversationService service;

    @Test
    void startReturns201WithLocation() throws Exception {
        when(service.start()).thenReturn(new ConversationService.Reply("abc", "Hi!", "AWAITING_INTENT", null, 0, false, 1));
        mvc.perform(post("/api/v1/conversations"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/conversations/abc"))
                .andExpect(jsonPath("$.reply").value("Hi!"));
    }

    @Test
    void messageDelegatesWithMessageId() throws Exception {
        when(service.handle("abc", "m1", "where is my order"))
                .thenReturn(new ConversationService.Reply("abc", "What's your order number?", "FILLING_SLOTS", "check_order_status", 0.8, false, 2));
        mvc.perform(post("/api/v1/conversations/abc/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messageId\":\"m1\",\"text\":\"where is my order\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("FILLING_SLOTS"))
                .andExpect(jsonPath("$.intent").value("check_order_status"));
    }

    @Test
    void invalidBodyIs400AndNeverReachesService() throws Exception {
        mvc.perform(post("/api/v1/conversations/abc/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messageId\":\"\",\"text\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request"));
        verify(service, never()).handle(any(), any(), any());
    }

    @Test
    void domainErrorsMapToProblemDetails() throws Exception {
        when(service.get("missing")).thenThrow(new SessionNotFoundException("missing"));
        mvc.perform(get("/api/v1/conversations/missing")).andExpect(status().isNotFound());

        when(service.handle(eq("busy"), any(), any())).thenThrow(new VersionConflictException("busy", 3));
        mvc.perform(post("/api/v1/conversations/busy/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"messageId\":\"m1\",\"text\":\"hi\"}"))
                .andExpect(status().isConflict());
    }
}
