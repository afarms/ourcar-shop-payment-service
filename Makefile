PYTHON ?= python

.PHONY: webhook
webhook:
	@$(PYTHON) -B sign_webhook.py
