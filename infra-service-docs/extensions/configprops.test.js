/* Copyright 2017 - 2026 the TODAY authors. */
'use strict'

const { test } = require('node:test')
const assert = require('node:assert/strict')
const { toProperties, register } = require('./configprops')

test('converts nested service instances, scalar types and multiple documents', () => {
  assert.equal(toProperties(`infra:
  service:
    discovery:
      simple:
        instances:
          parcels:
            - host: localhost
              port: 9000
              secure: false
---
empty: null`), `infra.service.discovery.simple.instances.parcels[0].host=localhost
infra.service.discovery.simple.instances.parcels[0].port=9000
infra.service.discovery.simple.instances.parcels[0].secure=false
#---
empty=`)
})

test('escapes Properties keys, multiline strings and backslashes', () => {
  assert.equal(toProperties('"a:b": " leading"\nmessage: "line1\\nline2"\npath: \'C:\\temp\''),
    'a\\:b=\\ leading\nmessage=line1\\nline2\npath=C:\\\\temp')
})

test('rejects invalid roots and cyclic aliases', () => {
  assert.throws(() => toProperties('- item'), /mapping/)
  assert.throws(() => toProperties('node: &node\n  child: *node'), /cyclic/)
})

test('renders both tabs with the Asciidoctor tabs extension', () => {
  const asciidoctor = require('@asciidoctor/core')()
  const registry = asciidoctor.Extensions.create()
  require('@asciidoctor/tabs').register(registry)
  register(registry)
  const html = asciidoctor.convert('[configprops,yaml]\n----\ninfra:\n  service:\n    server:\n      port: 0\n----',
    { extension_registry: registry })
  assert.match(html, /class="tabpanel"/)
  assert.match(html, /language-yaml/)
  assert.match(html, /language-properties/)
  assert.match(html, /infra\.service\.server\.port=0/)
})
