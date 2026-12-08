// Nostr login: NIP-07 browser extensions and NIP-46 remote signers.
// Talks to /login/nostr/challenge (Datastar SSE) and /login/nostr/verify.
import { generateSecretKey, getPublicKey } from 'https://esm.sh/nostr-tools@2.26.1/pure'
import { BunkerSigner, createNostrConnectURI, parseBunkerInput } from 'https://esm.sh/nostr-tools@2.26.1/nip46'
import { SimplePool } from 'https://esm.sh/nostr-tools@2.26.1/pool'

const root = document.getElementById('nostr-login')
if (root) init(root)

function init(root) {
  const relays = (root.dataset.relays || '').split(',').map((relay) => relay.trim()).filter(Boolean)
  const origin = root.dataset.origin
  const challengeUrl = root.dataset.challengeUrl
  const verifyUrl = root.dataset.verifyUrl
  const pool = new SimplePool()
  let qr = null
  let busy = false

  const tell = (state, message = '') => {
    root.dispatchEvent(new CustomEvent('galt-nostr-state', { detail: { state, message } }))
  }

  async function challenge() {
    const response = await fetch(challengeUrl, {
      headers: { 'Datastar-Request': 'true' },
      credentials: 'same-origin',
    })
    const text = await response.text()
    const signals = text.match(/data: signals (.*)/)
    if (!response.ok || !signals) throw new Error('Could not start a Nostr login. Reload the page.')
    const payload = JSON.parse(signals[1])
    if (!payload.challenge) throw new Error('Could not start a Nostr login. Reload the page.')
    return payload.challenge
  }

  async function submit(signer) {
    const challengeHex = await challenge()
    const template = {
      kind: 22242,
      created_at: Math.floor(Date.now() / 1000),
      tags: [['relay', origin]],
      content: challengeHex,
    }
    const event = await signer.signEvent(template)
    const response = await fetch(verifyUrl, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      credentials: 'same-origin',
      body: JSON.stringify({ event }),
    })
    const result = await response.json().catch(() => ({}))
    if (!response.ok) throw new Error(result.reason || 'Nostr login was refused.')
    window.location.assign(result.redirect)
  }

  window.galtNostr = {
    async extensionLogin() {
      if (busy) return
      if (!window.nostr) {
        tell('no-ext', 'No Nostr extension detected. Install Alby or nos2x, then reload.')
        return
      }
      busy = true
      try {
        tell('signing', 'Waiting for your extension to sign the login…')
        await submit(window.nostr)
      } catch (error) {
        tell('rejected', error.message || 'The extension did not sign the login.')
      } finally {
        busy = false
      }
    },

    async connect(uri) {
      if (busy) return
      if (!uri || !uri.trim()) {
        tell('rejected', 'Paste a bunker:// or nostrconnect:// URI first.')
        return
      }
      busy = true
      const secretKey = generateSecretKey()
      let signer
      try {
        tell('connecting', 'Connecting to your signer…')
        if (uri.trim().startsWith('nostrconnect://')) {
          signer = await BunkerSigner.fromURI(secretKey, uri.trim(), { pool })
        } else {
          const pointer = await parseBunkerInput(uri.trim())
          if (!pointer) throw new Error('That does not look like a bunker URI.')
          signer = BunkerSigner.fromBunker(secretKey, pointer, { pool })
          await signer.connect()
        }
        tell('signing', 'Approve the signature prompt in your signer.')
        await submit(signer)
      } catch (error) {
        tell('rejected', error.message || 'Could not connect to that signer.')
      } finally {
        busy = false
        if (signer) signer.close()
      }
    },

    startQr() {
      if (qr) {
        root.dispatchEvent(new CustomEvent('galt-nostr-connect-uri', { detail: { uri: qr.uri } }))
        return
      }
      const secretKey = generateSecretKey()
      const uri = createNostrConnectURI({
        clientPubkey: getPublicKey(secretKey),
        relays: relays.length ? relays : ['wss://relay.damus.io', 'wss://nos.lol'],
        secret: crypto.randomUUID(),
        name: 'GALT',
        url: window.location.origin,
      })
      qr = { uri }
      root.dispatchEvent(new CustomEvent('galt-nostr-connect-uri', { detail: { uri } }))
      busy = true
      tell('connecting', 'Waiting for your signer to scan the QR code…')
      BunkerSigner.fromURI(secretKey, uri, { pool })
        .then((signer) => submit(signer).finally(() => signer.close()))
        .catch((error) => tell('rejected', error.message || 'The signer did not connect.'))
        .finally(() => {
          busy = false
        })
    },
  }

  if (!window.nostr) tell('no-ext')
}
