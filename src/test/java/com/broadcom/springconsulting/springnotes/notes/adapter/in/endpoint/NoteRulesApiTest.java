package com.broadcom.springconsulting.springnotes.notes.adapter.in.endpoint;

import com.broadcom.springconsulting.springnotes.DataTestcontainersConfiguration;
import com.broadcom.springconsulting.springnotes.notes.configuration.NotesConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jdbc.test.autoconfigure.DataJdbcTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.accept.DefaultApiVersionStrategy;
import org.springframework.web.accept.SemanticApiVersionParser;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// The rules themselves are covered by NoteTest. This checks which status code a caller gets for them,
// through the real endpoint, services and Postgres, because NotesEndpointTest replaces the use cases.
@DataJdbcTest
@Transactional( propagation = Propagation.NOT_SUPPORTED )
@AutoConfigureTestDatabase( replace = AutoConfigureTestDatabase.Replace.NONE )
@Import( { NotesConfiguration.class, DataTestcontainersConfiguration.class } )
class NoteRulesApiTest {

    static final String OWNER = "note-rules-api-test";

    @Autowired
    NotesEndpoint endpoint;

    @Autowired
    JdbcTemplate jdbcTemplate;

    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        var jwt = Jwt.withTokenValue( "token" ).header( "alg", "none" ).subject( OWNER ).build();
        SecurityContextHolder.getContext().setAuthentication( new JwtAuthenticationToken( jwt ) );

        mockMvc = MockMvcBuilders.standaloneSetup( endpoint )
                .setCustomArgumentResolvers( new AuthenticationPrincipalArgumentResolver() )
                .setApiVersionStrategy( new DefaultApiVersionStrategy(
                        List.of( request -> request.getHeader( "API-Version" ) ), new SemanticApiVersionParser(), true, null, true, null, null ) )
                .build();
    }

    @AfterEach
    void cleanUp() {
        SecurityContextHolder.clearContext();
        jdbcTemplate.update( "DELETE FROM note_events WHERE owner = ?", OWNER );
        jdbcTemplate.update( "DELETE FROM notes WHERE owner = ?", OWNER );
    }

    @Test
    void editingAChecklistWithoutContent_isOk() throws Exception {

        var id = created( """
                {"title":"Groceries","type":"LIST","items":["Milk"]}""" );

        send( put( "/notes/{id}", id ), """
                {"title":"Weekly shop"}""" )
                .andExpect( status().isOk() )
                .andExpect( jsonPath( "$.title" ).value( "Weekly shop" ) )
                .andExpect( jsonPath( "$.items[0].text" ).value( "Milk" ) );

        assertThat( jdbcTemplate.queryForObject( "SELECT title FROM notes WHERE id = ?::uuid", String.class, id ) ).isEqualTo( "Weekly shop" );

    }

    @Test
    void editingATextNoteWithoutContent_isABadRequest() throws Exception {

        var id = created( """
                {"title":"Title","content":"Content"}""" );

        send( put( "/notes/{id}", id ), """
                {"title":"New title"}""" )
                .andExpect( status().isBadRequest() );

    }

    @Test
    void addingAnItemToATextNote_isABadRequest() throws Exception {

        var id = created( """
                {"title":"Title","content":"Content"}""" );

        send( post( "/notes/{id}/items", id ), """
                {"text":"Milk"}""" )
                .andExpect( status().isBadRequest() );

    }

    @Test
    void creatingATextNoteWithItems_isABadRequest() throws Exception {

        create( """
                {"title":"Title","content":"Content","type":"TEXT","items":["Milk"]}""" )
                .andExpect( status().isBadRequest() );

        assertNothingStored();

    }

    @Test
    void creatingAChecklistWithABlankItem_isABadRequest() throws Exception {

        create( """
                {"title":"Groceries","type":"LIST","items":["Milk"," "]}""" )
                .andExpect( status().isBadRequest() );
        create( """
                {"title":"Groceries","type":"LIST","items":["Milk",null]}""" )
                .andExpect( status().isBadRequest() );

        assertNothingStored();

    }

    // An emoji is two Java chars but one Postgres character, so it proves both count the same way.
    @Test
    void aTitle_fitsUpToTheColumnsLength_andIsABadRequestBeyondIt() throws Exception {

        var longest = "\uD83D\uDCDD".repeat( 255 );
        var id = created( """
                {"title":"%s","content":"Content"}""".formatted( longest ) );

        send( put( "/notes/{id}", id ), """
                {"title":"%s","content":"New content"}""".formatted( longest ) )
                .andExpect( status().isOk() );

        create( """
                {"title":"%sx","content":"Content"}""".formatted( longest ) )
                .andExpect( status().isBadRequest() );
        send( put( "/notes/{id}", id ), """
                {"title":"%sx","content":"Content"}""".formatted( longest ) )
                .andExpect( status().isBadRequest() );

    }

    private String created( String body ) throws Exception {
        var response = create( body ).andExpect( status().isCreated() ).andReturn().getResponse().getContentAsString();

        return JsonPath.read( response, "$.id" );
    }

    private ResultActions create( String body ) throws Exception {
        return send( post( "/notes" ), body );
    }

    private ResultActions send( MockHttpServletRequestBuilder request, String body ) throws Exception {
        return mockMvc.perform( request
                .header( "API-Version", "1" )
                .contentType( MediaType.APPLICATION_JSON )
                .content( body ) );
    }

    private void assertNothingStored() {
        assertThat( jdbcTemplate.queryForObject( "SELECT count(*) FROM note_events WHERE owner = ?", Integer.class, OWNER ) ).isZero();
        assertThat( jdbcTemplate.queryForObject( "SELECT count(*) FROM notes WHERE owner = ?", Integer.class, OWNER ) ).isZero();
    }

}
