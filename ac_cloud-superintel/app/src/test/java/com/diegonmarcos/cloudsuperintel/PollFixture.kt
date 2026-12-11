package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.superapp.chat.MattermostPoll
import com.diegonmarcos.superapp.chat.MattermostPolls
import org.json.JSONObject

/** #2087 A poll as the bridge sends it: props.c3_poll v1 plus one attachment action per option. */
object PollFixture {
    fun poll(multiple: Boolean = false, closed: Boolean = false, votes: String = """{"0":["ann","bob"],"1":["cy"]}"""): MattermostPoll = MattermostPolls.parse(JSONObject(
        """{"c3_poll":{"v":1,"poll_id":"p1","telegram_poll_id":null,"question":"Lunch?","options":["Pizza","Sushi","Soup"],"multiple":$multiple,"closed":$closed,"votes":$votes},
            "attachments":[{"actions":[{"id":"a0"},{"id":"a1"},{"id":"a2"}]}]}""",
    ))!!
}
