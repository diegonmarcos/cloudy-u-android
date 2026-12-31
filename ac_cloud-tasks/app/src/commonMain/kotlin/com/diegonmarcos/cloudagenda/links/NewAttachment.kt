package com.diegonmarcos.cloudagenda.links

import com.diegonmarcos.cloudagenda.data.Attachment
import com.diegonmarcos.cloudagenda.data.AttachmentKind
import com.diegonmarcos.cloudagenda.data.newEntityId

/** An id the pickers hand back, as the attachment a task stores. */
fun newAttachment(kind: AttachmentKind, uri: String, label: String) = Attachment(newEntityId(), kind, uri, label)
